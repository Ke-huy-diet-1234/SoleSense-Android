package com.example.solesense.repository

import android.util.Log
import com.example.solesense.ai.CatalogAnalysisResult
import com.example.solesense.ai.CatalogQueryAnalyzer
import com.example.solesense.data.repository.ProductRepository
import com.example.solesense.model.catalog.Brand
import com.example.solesense.model.catalog.Category
import com.example.solesense.model.catalog.Product
import com.example.solesense.model.catalog.Variant
import com.example.solesense.model.chat.Chat
import com.example.solesense.model.chat.Message
import com.example.solesense.model.order.Voucher
import com.example.solesense.model.support.SupportRequest
import com.example.solesense.push.FcmTokenManager
import com.example.solesense.push.PushDispatchClient
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.RequestOptions
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.text.NumberFormat
import java.util.Locale
import java.util.UUID

data class ProductWithVariants(
    val product: Product,
    val variants: List<Variant>
)

class ChatRepository(
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(),
    private val productRepository: ProductRepository = ProductRepository(),
    private val voucherRepository: VoucherRepository = VoucherRepository(),
    private val brandRepository: BrandRepository = BrandRepository(),
    private val categoryRepository: CategoryRepository = CategoryRepository()
) {

    companion object {
        private const val TAG = "ChatRepository"
        const val CURRENT_CHAT_SCHEMA_VERSION = 4
        @Volatile
        private var hasRunLegacyWipeInSession = false
    }

    /**
     * Kiểm tra phiên bản schema hội thoại.
     * Lưu ý bảo mật & toàn vẹn dữ liệu: Không quét hay xóa toàn bộ collection `chats` / `supportRequests`
     * của người dùng khác từ phía Client; việc nâng cấp schema chỉ thực hiện cục bộ trên `chat_{userId}`
     * của chính người dùng đang đăng nhập trong hàm [getOrCreateChat].
     */
    suspend fun ensureCleanHistoryMigration() {
        hasRunLegacyWipeInSession = true
    }

    /**
     * Lấy hoặc tạo phòng chat duy nhất cho một User theo định dạng doc: chats/chat_{userId}
     */
    suspend fun getOrCreateChat(userId: String): Chat {
        ensureCleanHistoryMigration()

        val chatId = "chat_$userId"
        val docRef = db.collection("chats").document(chatId)
        val snapshot = docRef.get().await()

        val existingVersion = snapshot.getLong("schemaVersion")?.toInt() ?: 0
        if (snapshot.exists() && existingVersion >= CURRENT_CHAT_SCHEMA_VERSION) {
            return snapshot.toObject(Chat::class.java) ?: Chat(
                chatId = chatId,
                userId = userId,
                schemaVersion = CURRENT_CHAT_SCHEMA_VERSION
            )
        } else {
            // Nếu doc cũ vẫn còn sót messages, xóa sạch trước khi khởi tạo mới
            if (snapshot.exists()) {
                try {
                    val oldMsgs = docRef.collection("messages").get().await()
                    for (m in oldMsgs.documents) {
                        m.reference.delete().await()
                    }
                } catch (_: Exception) {}
            }

            val newChat = Chat(
                chatId = chatId,
                userId = userId,
                mode = "AI",
                status = "ACTIVE",
                createdAt = Timestamp.now(),
                updatedAt = Timestamp.now(),
                schemaVersion = CURRENT_CHAT_SCHEMA_VERSION
            )
            docRef.set(newChat).await()

            // Tạo tin nhắn chào mở đầu từ SoleSense AI
            val welcomeMsg = Message(
                messageId = UUID.randomUUID().toString(),
                senderType = "AI",
                senderName = "SoleSense AI",
                content = "Xin chào! Mình là SoleSense AI, trợ lý tư vấn chọn giày, chọn size và so sánh sản phẩm. Bạn đang tìm đôi giày chạy bộ hay sneaker nào hôm nay?",
                messageType = "TEXT",
                suggestedQuestions = listOf(
                    "Các mẫu giày chạy bộ phù hợp",
                    "Sản phẩm nào đang có giá rẻ nhất?",
                    "Chân dài 25.5cm mang size mấy?",
                    "So sánh Gel-Nimbus 26 và Gel-Kayano 30"
                ),
                sendStatus = "COMPLETED",
                createdAt = Timestamp.now()
            )
            docRef.collection("messages").document(welcomeMsg.messageId).set(welcomeMsg).await()
            return newChat
        }
    }

    /**
     * Lắng nghe realtime dữ liệu của Chat Document (Mode, Status, Nhân viên hỗ trợ, v.v.)
     */
    fun getChatFlow(chatId: String): Flow<Chat?> = callbackFlow {
        val listener = db.collection("chats").document(chatId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    trySend(null)
                    return@addSnapshotListener
                }
                val chat = snapshot?.toObject(Chat::class.java)
                trySend(chat)
            }
        awaitClose { listener.remove() }
    }

    /**
     * Lắng nghe realtime danh sách tin nhắn theo thứ tự thời gian tăng dần
     */
    fun getMessagesFlow(chatId: String): Flow<List<Message>> = callbackFlow {
        val listener = db.collection("chats").document(chatId)
            .collection("messages")
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val messages = snapshot?.toObjects(Message::class.java) ?: emptyList()
                // Ẩn các tin nhắn AI đã bị CANCELLED (do khách chuyển sang nhân viên khi AI đang xử lý)
                val visibleMessages = messages.filter { it.sendStatus != "CANCELLED" }
                trySend(visibleMessages)
            }
        awaitClose { listener.remove() }
    }

    /**
     * Gửi tin nhắn từ người dùng (Customer) hoặc nhân viên (Staff)
     */
    suspend fun sendMessage(chatId: String, message: Message): Result<String> {
        return try {
            val messageId = if (message.messageId.isNotEmpty()) message.messageId else UUID.randomUUID().toString()
            val msgToSave = message.copy(messageId = messageId, createdAt = Timestamp.now())

            val chatRef = db.collection("chats").document(chatId)
            val msgRef = chatRef.collection("messages").document(messageId)

            msgRef.set(msgToSave).await()

            // Cập nhật lastMessage của chat
            chatRef.update(
                mapOf(
                    "lastMessage" to msgToSave.content,
                    "lastMessageAt" to Timestamp.now(),
                    "updatedAt" to Timestamp.now()
                )
            ).await()

            // Nếu khách đang ở trạng thái chờ nhân viên (WAITING) và gửi thêm tin nhắn,
            // cập nhật previewMessage trong supportRequests để nhân viên thấy câu hỏi mới nhất.
            // Nếu đang ở trạng thái ASSIGNED, đẩy Thông báo màn hình đích danh cho nhân viên đang phụ trách!
            if (msgToSave.senderType == "USER") {
                val chatSnap = chatRef.get().await()
                val mode = chatSnap.getString("mode") ?: "AI"
                val status = chatSnap.getString("status") ?: "ACTIVE"
                val currentReqId = chatSnap.getString("currentRequestId")
                val assignedStaffId = chatSnap.getString("assignedStaffId")
                if (mode == "HUMAN" && status == "WAITING" && !currentReqId.isNullOrEmpty()) {
                    try {
                        db.collection("supportRequests").document(currentReqId).update(
                            "previewMessage", msgToSave.content
                        ).await()
                    } catch (_: Exception) {}
                } else if (mode == "HUMAN" && status == "ASSIGNED" && !assignedStaffId.isNullOrBlank()) {
                    val senderDisplay = msgToSave.senderName?.ifBlank { "Khách hàng" } ?: "Khách hàng"
                    PushDispatchClient.pushToUser(
                        targetUserId = assignedStaffId,
                        title = "Tin nhắn mới từ $senderDisplay",
                        body = msgToSave.content,
                        type = "SUPPORT_CHAT",
                        targetRole = "SUPPORT",
                        referenceId = currentReqId,
                        chatId = chatId,
                        notificationId = "staff_chat_$messageId"
                    )
                }
            } else if (msgToSave.senderType == "STAFF") {
                // Nhân viên CSKH trả lời -> Đẩy Thông báo màn hình trực tiếp về máy Khách hàng
                val customerUid = chatId.removePrefix("chat_")
                if (customerUid.isNotBlank()) {
                    val staffDisplay = msgToSave.senderName?.ifBlank { "Chuyên viên SoleSense" } ?: "Chuyên viên SoleSense"
                    PushDispatchClient.pushToUser(
                        targetUserId = customerUid,
                        title = "$staffDisplay đã nhắn tin",
                        body = msgToSave.content,
                        type = "CHAT",
                        targetRole = "CUSTOMER",
                        referenceId = chatId,
                        chatId = chatId,
                        notificationId = "user_chat_$messageId"
                    )
                }
            }

            Result.success(messageId)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Cập nhật tin nhắn (nội dung, trạng thái xử lý, v.v.)
     */
    suspend fun updateMessage(chatId: String, messageId: String, updates: Map<String, Any?>): Result<Unit> {
        return try {
            db.collection("chats").document(chatId)
                .collection("messages").document(messageId)
                .update(updates).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Lấy danh sách sản phẩm kèm toàn bộ biến thể (size, màu, tồn kho) chuẩn từ Firestore
     */
    private suspend fun fetchCatalogWithVariants(): List<ProductWithVariants> = coroutineScope {
        val allProducts = productRepository.getProducts().getOrDefault(emptyList())
            .filter { it.status != "DISABLED" }
        allProducts.map { product ->
            async {
                val variants = productRepository.getVariantsByProductId(product.productId)
                    .getOrDefault(emptyList())
                    .filter { it.status != "DISABLED" }
                ProductWithVariants(product, variants)
            }
        }.awaitAll()
    }

    private suspend fun fetchActiveVouchersSafely(): List<Voucher> {
        return runCatching {
            voucherRepository.getActiveVouchers().getOrDefault(emptyList())
        }.onFailure { e ->
            Log.w(TAG, "Không tải được danh sách Voucher trực tiếp: ${e.message}")
        }.getOrDefault(emptyList())
    }

    private suspend fun fetchActiveBrandsSafely(): List<Brand> {
        return runCatching {
            brandRepository.getActiveBrands().getOrDefault(emptyList())
        }.onFailure { e ->
            Log.w(TAG, "Không tải được danh sách Thương hiệu trực tiếp: ${e.message}")
        }.getOrDefault(emptyList())
    }

    private suspend fun fetchActiveCategoriesSafely(): List<Category> {
        return runCatching {
            categoryRepository.getActiveCategories().getOrDefault(emptyList())
        }.onFailure { e ->
            Log.w(TAG, "Không tải được danh sách Danh mục trực tiếp: ${e.message}")
        }.getOrDefault(emptyList())
    }

    /**
     * Đối chiếu trực tiếp sản phẩm đính kèm (nếu có) từ Firestore để cung cấp ngữ cảnh tồn kho chính xác
     */
    private suspend fun buildVerifiedProductContextNote(userMessage: Message): String {
        val attachedProductId = userMessage.productId
        if (attachedProductId.isNullOrEmpty()) return ""

        val freshProduct = productRepository.getProductById(attachedProductId).getOrNull()
        if (freshProduct == null || freshProduct.status == "DISABLED") {
            return "LƯU Ý QUAN TRỌNG: Sản phẩm (ID: $attachedProductId, Tên: ${userMessage.productName ?: "Không rõ"}) khách đang hỏi hiện đã NGỪNG KINH DOANH (DISABLED). Tuyệt đối KHÔNG thêm ID này vào `recommendations`; hãy thông báo lịch sự cho khách và gợi ý mẫu đang kinh doanh tương đương."
        }

        val freshVariants = productRepository.getVariantsByProductId(freshProduct.productId)
            .getOrDefault(emptyList())
            .filter { it.status != "DISABLED" }
        val effectivePrice = freshProduct.salePrice ?: freshProduct.basePrice
        val matchedVariant = freshVariants.find {
            it.color.equals(userMessage.productColor, ignoreCase = true) &&
                it.size.equals(userMessage.productSize, ignoreCase = true)
        }

        val variantStockNote = if (matchedVariant != null) {
            if (matchedVariant.stock > 0 && matchedVariant.status == "ACTIVE") {
                "Biến thể Màu ${matchedVariant.color} - Size ${matchedVariant.size} hiện CÒN ${matchedVariant.stock} đôi (Giá biến thể: ${formatVnd(matchedVariant.price)})."
            } else {
                val availableSizes = freshVariants.filter { it.stock > 0 && it.status == "ACTIVE" }
                    .joinToString(", ") { "${it.color} size ${it.size} (còn ${it.stock})" }
                "Biến thể Màu ${userMessage.productColor} - Size ${userMessage.productSize} hiện ĐÃ HẾT HÀNG. Các biến thể còn hàng của mẫu này: ${availableSizes.ifEmpty { "Hiện tất cả biến thể đều tạm hết hàng" }}."
            }
        } else {
            "Giá hiện tại trên hệ thống: ${formatVnd(effectivePrice)}, tổng tồn kho: ${freshProduct.totalStockQuantity}."
        }
        return "Khách đang hỏi trực tiếp về sản phẩm '${freshProduct.name}' (ID: ${freshProduct.productId}), Giá chuẩn mới nhất từ hệ thống: ${formatVnd(effectivePrice)}. $variantStockNote"
    }

    /**
     * Gọi xử lý phản hồi từ AI (Gemini qua Firebase AI Logic) với cơ chế Sliding Window,
     * đối chiếu dữ liệu thực tế (Sản phẩm, Biến thể, Voucher, Hãng, Danh mục) từ Firestore và hậu kiểm (Post-validation).
     */
    suspend fun processAiResponse(
        chatId: String,
        userMessage: Message,
        recentMessages: List<Message>
    ) {
        // Kiểm tra trạng thái mới nhất của Chat trước khi tạo phản hồi AI
        val chatDoc = try {
            db.collection("chats").document(chatId).get().await()
        } catch (_: Exception) {
            null
        }
        if (chatDoc != null && (chatDoc.getString("mode") ?: "AI") != "AI") {
            return
        }

        val aiMessageId = UUID.randomUUID().toString()
        val aiPlaceholder = Message(
            messageId = aiMessageId,
            senderType = "AI",
            senderName = "SoleSense AI",
            content = "",
            messageType = "TEXT",
            sendStatus = "PROCESSING",
            createdAt = Timestamp.now()
        )

        // 1. Lưu tin nhắn AI với trạng thái PROCESSING
        sendMessage(chatId, aiPlaceholder)

        try {
            // 2. Lấy toàn bộ danh mục sản phẩm + biến thể + voucher + hãng + danh mục từ Firestore
            val catalog = fetchCatalogWithVariants()
            val vouchers = fetchActiveVouchersSafely()
            val brands = fetchActiveBrandsSafely()
            val categories = fetchActiveCategoriesSafely()
            val verifiedProductContextNote = buildVerifiedProductContextNote(userMessage)
            val windowMessages = recentMessages
                .filter { it.messageId != aiMessageId && it.messageId != userMessage.messageId }
                .takeLast(12)

            val finalResult = evaluateAiConsultation(
                userMessage = userMessage,
                windowMessages = windowMessages,
                catalog = catalog,
                vouchers = vouchers,
                brands = brands,
                categories = categories,
                verifiedProductContextNote = verifiedProductContextNote
            )

            // 6. Kiểm tra lại trạng thái Chat trước khi ghi kết quả:
            // Nếu trong lúc AI đang xử lý mà khách bấm "Gặp nhân viên" (chuyển sang HUMAN),
            // tuyệt đối KHÔNG ghi đè câu trả lời của AI vào hội thoại của nhân viên!
            val latestChatSnap = db.collection("chats").document(chatId).get().await()
            val latestMode = latestChatSnap.getString("mode") ?: "AI"
            if (latestMode != "AI") {
                updateMessage(
                    chatId = chatId,
                    messageId = aiMessageId,
                    updates = mapOf("sendStatus" to "CANCELLED")
                )
                return
            }

            // 7. Cập nhật tin nhắn AI thành COMPLETED
            updateMessage(
                chatId,
                aiMessageId,
                mapOf(
                    "content" to finalResult.reply,
                    "sendStatus" to "COMPLETED",
                    "eventCode" to finalResult.eventCode,
                    "recommendedProductIds" to finalResult.recommendedProductIds,
                    "recommendationReasons" to finalResult.recommendationReasons,
                    "recommendationExplanations" to finalResult.recommendationExplanations,
                    "suggestedQuestions" to finalResult.suggestedQuestions
                )
            )

            db.collection("chats").document(chatId).update(
                mapOf(
                    "lastMessage" to finalResult.reply,
                    "lastMessageAt" to Timestamp.now(),
                    "updatedAt" to Timestamp.now()
                )
            ).await()

        } catch (e: CancellationException) {
            // Bị hủy chủ động khi khách chuyển sang Nhân viên
            updateMessage(
                chatId = chatId,
                messageId = aiMessageId,
                updates = mapOf("sendStatus" to "CANCELLED")
            )
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Lỗi khi xử lý phản hồi AI", e)
            updateMessage(
                chatId,
                aiMessageId,
                mapOf(
                    "content" to "Rất tiếc, kết nối tới hệ thống tư vấn đang bị gián đoạn. Bạn vui lòng nhấn Thử lại nhé.",
                    "sendStatus" to "FAILED"
                )
            )
        }
    }

    /**
     * Điều phối gọi Gemini JSON (với generationConfig chuẩn) + parse cấu trúc + dự phòng CatalogQueryAnalyzer + hậu kiểm 0 hallucination.
     */
    private suspend fun evaluateAiConsultation(
        userMessage: Message,
        windowMessages: List<Message>,
        catalog: List<ProductWithVariants>,
        vouchers: List<Voucher>,
        brands: List<Brand>,
        categories: List<Category>,
        verifiedProductContextNote: String
    ): CatalogAnalysisResult {
        val allProducts = catalog.map { it.product }
        val normalizedAscii = CatalogQueryAnalyzer.normalizeAscii(userMessage.content)
        val isEndingConversation = normalizedAscii.contains("ket thuc") ||
            normalizedAscii.contains("tam biet") ||
            normalizedAscii == "bye" ||
            normalizedAscii.startsWith("bye ") ||
            normalizedAscii.contains("dung tro chuyen") ||
            normalizedAscii.contains("xong roi") ||
            normalizedAscii.contains("khong hoi nua")

        if (isEndingConversation) {
            return CatalogQueryAnalyzer.analyze(
                userMessage = userMessage,
                catalog = catalog,
                vouchers = vouchers,
                brands = brands,
                categories = categories,
                recentMessages = windowMessages,
                verifiedProductContextNote = verifiedProductContextNote
            )
        }

        val systemInstructionText = buildSystemInstruction(
            catalog = catalog,
            vouchers = vouchers,
            brands = brands,
            categories = categories
        )
        val userPromptText = buildConversationPrompt(
            userMessage = userMessage,
            recentMessages = windowMessages,
            catalog = catalog,
            verifiedProductContextNote = verifiedProductContextNote
        )

        val rawGeminiOutput = callGeminiWithFallbackModels(
            systemInstructionText = systemInstructionText,
            promptText = userPromptText
        )

        if (!rawGeminiOutput.isNullOrBlank()) {
            var parsedReply = ""
            val recommendedIds = mutableListOf<String>()
            val reasonsMap = mutableMapOf<String, String>()
            val explanationsMap = mutableMapOf<String, List<String>>()
            val questionsList = mutableListOf<String>()

            val parseSuccess = parseStructuredAiOutput(
                rawOutput = rawGeminiOutput,
                validProducts = allProducts,
                catalog = catalog,
                outReply = { parsedReply = it },
                recommendedIds = recommendedIds,
                reasonsMap = reasonsMap,
                explanationsMap = explanationsMap,
                questionsList = questionsList
            )

            if (parseSuccess && parsedReply.isNotBlank()) {
                return CatalogQueryAnalyzer.postValidateResult(
                    CatalogAnalysisResult(
                        reply = parsedReply,
                        recommendedProductIds = recommendedIds,
                        recommendationReasons = reasonsMap,
                        recommendationExplanations = explanationsMap,
                        suggestedQuestions = questionsList
                    ),
                    allProducts
                )
            }

            // Nếu đầu ra không phải mảnh JSON bị cắt cụt mà là văn bản tiếng Việt hoàn chỉnh
            val trimmed = rawGeminiOutput.trim()
            val looksLikeBrokenJson = trimmed.startsWith("{") || trimmed.startsWith("```") || trimmed.contains("\"reply\"")
            if (!looksLikeBrokenJson && trimmed.isNotEmpty()) {
                return CatalogQueryAnalyzer.postValidateResult(
                    CatalogAnalysisResult(
                        reply = trimmed,
                        suggestedQuestions = listOf("Kiểm tra size còn hàng?", "So sánh chi tiết các mẫu")
                    ),
                    allProducts
                )
            }
        }

        // Dự phòng thông minh qua CatalogQueryAnalyzer truy vấn trực tiếp trên dữ liệu thật
        val fallbackIds = mutableListOf<String>()
        val fallbackReasons = mutableMapOf<String, String>()
        val fallbackExplanations = mutableMapOf<String, List<String>>()
        val fallbackQuestions = mutableListOf<String>()
        val fallbackReply = generateSmartCatalogResponse(
            userMessage = userMessage,
            catalog = catalog,
            vouchers = vouchers,
            brands = brands,
            categories = categories,
            recentMessages = windowMessages,
            verifiedProductContextNote = verifiedProductContextNote,
            recommendedIds = fallbackIds,
            reasonsMap = fallbackReasons,
            explanationsMap = fallbackExplanations,
            questionsList = fallbackQuestions
        )

        return CatalogQueryAnalyzer.postValidateResult(
            CatalogAnalysisResult(
                reply = fallbackReply,
                recommendedProductIds = fallbackIds,
                recommendationReasons = fallbackReasons,
                recommendationExplanations = fallbackExplanations,
                suggestedQuestions = fallbackQuestions
            ),
            allProducts
        )
    }

    /**
     * Gọi Firebase AI Logic với cấu hình JSON có cấu trúc (`responseMimeType = "application/json"`,
     * `thinkingLevel = ThinkingLevel.LOW` cho họ Gemini 3.x; không truyền `temperature` đã deprecated trên 3.x)
     * và chuỗi model đang hoạt động (`gemini-3.5-flash-lite` -> `gemini-3.5-flash` -> `gemini-3.8-flash`).
     */
    private suspend fun callGeminiWithFallbackModels(
        systemInstructionText: String,
        promptText: String
    ): String? {
        val candidateModels = listOf(
            "gemini-3.5-flash-lite",
            "gemini-3.5-flash",
            "gemini-3.8-flash"
        )
        val firebaseAi = try {
            Firebase.ai(backend = GenerativeBackend.googleAI())
        } catch (e: Exception) {
            Log.e(
                TAG,
                "Không khởi tạo được Firebase.ai(googleAI): [${e::class.java.simpleName}] ${e.message} (cause=${e.cause?.message})",
                e
            )
            return null
        }

        val jsonGenerationConfig = generationConfig {
            responseMimeType = "application/json"
            thinkingConfig = thinkingConfig {
                thinkingLevel = ThinkingLevel.LOW
            }
        }
        val requestOptions = RequestOptions(timeoutInMillis = 25_000L)

        for (modelName in candidateModels) {
            try {
                val model = firebaseAi.generativeModel(
                    modelName = modelName,
                    generationConfig = jsonGenerationConfig,
                    systemInstruction = content { text(systemInstructionText) },
                    requestOptions = requestOptions
                )
                val response = model.generateContent(promptText)
                val text = response.text
                if (!text.isNullOrBlank()) {
                    Log.d(TAG, "Gemini model $modelName phản hồi thành công (${text.length} ký tự)")
                    return text
                } else {
                    Log.w(TAG, "Gemini model $modelName trả về chuỗi rỗng")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(
                    TAG,
                    "Model $modelName gặp lỗi: [${e::class.java.simpleName}] ${e.message} (cause=${e.cause?.message})"
                )
            }
        }
        Log.w(TAG, "Tất cả candidate models ($candidateModels) đều không phản hồi, chuyển sang CatalogQueryAnalyzer")
        return null
    }

    /**
     * Xây dựng System Instruction đầy đủ: Persona chuyên gia, bảng size EU 36-45 + chân bè/thon,
     * chính sách cửa hàng, thương hiệu, danh mục, voucher trực tiếp và Few-Shot JSON.
     */
    internal fun buildSystemInstruction(
        catalog: List<ProductWithVariants>,
        vouchers: List<Voucher> = emptyList(),
        brands: List<Brand> = emptyList(),
        categories: List<Category> = emptyList()
    ): String {
        return CatalogQueryAnalyzer.buildSystemInstruction(
            catalog = catalog,
            vouchers = vouchers,
            brands = brands,
            categories = categories
        )
    }

    /**
     * Xây dựng Prompt cuộc hội thoại theo kỹ thuật Cửa sổ trượt (Sliding Window) kèm thứ tự sản phẩm đã gợi ý
     * để hỗ trợ chính xác các câu hỏi nối tiếp ("Đôi đầu tiên còn size 41 không?", "So sánh 2 đôi trên").
     */
    private fun buildConversationPrompt(
        userMessage: Message,
        recentMessages: List<Message>,
        catalog: List<ProductWithVariants>,
        verifiedProductContextNote: String
    ): String {
        val productNameById = catalog.associate { it.product.productId to it.product.name }
        val sb = StringBuilder()
        if (verifiedProductContextNote.isNotEmpty()) {
            sb.appendLine("[NGỮ CẢNH SẢN PHẨM ĐÍNH KÈM TỪ MÀN HÌNH CHI TIẾT]:")
            sb.appendLine(verifiedProductContextNote)
            sb.appendLine()
        }

        if (recentMessages.isNotEmpty()) {
            sb.appendLine("[LỊCH SỬ HỘI THOẠI GẦN NHẤT (Sliding Window)]:")
            recentMessages.forEach { m ->
                val roleLabel = when (m.senderType) {
                    "USER" -> "Khách hàng"
                    "AI" -> "SoleSense AI"
                    "STAFF" -> "Nhân viên hỗ trợ (${m.senderName ?: "CSKH"})"
                    else -> null
                }
                if (roleLabel != null && m.content.isNotBlank()) {
                    val prodMeta = if (!m.productId.isNullOrEmpty()) {
                        " [Đính kèm SP: ${m.productName ?: m.productId}, Màu: ${m.productColor}, Size: ${m.productSize}]"
                    } else ""
                    val aiRecMeta = if (m.senderType == "AI" && m.recommendedProductIds.isNotEmpty()) {
                        val ordered = m.recommendedProductIds.mapIndexed { idx, id ->
                            "${idx + 1}. ${productNameById[id] ?: id} ($id)"
                        }.joinToString(", ")
                        " [Đã gợi ý theo thứ tự: $ordered]"
                    } else ""
                    sb.appendLine("- $roleLabel$prodMeta$aiRecMeta: ${m.content}")
                }
            }
            sb.appendLine()
        }

        sb.appendLine("[CÂU HỎI HIỆN TẠI CỦA KHÁCH HÀNG]:")
        sb.appendLine(userMessage.content)
        sb.appendLine("\nHãy phân tích kỹ mọi tiêu chí và trả về DUY NHẤT 1 JSON object hợp lệ theo định dạng đã quy định.")
        return sb.toString()
    }

    /**
     * Bóc tách JSON có cấu trúc từ Gemini (xử lý an toàn cả markdown fences ```json ... ``` và khoảng trắng thừa)
     */
    internal fun parseStructuredAiOutput(
        rawOutput: String,
        validProducts: List<Product>,
        catalog: List<ProductWithVariants>,
        outReply: (String) -> Unit,
        recommendedIds: MutableList<String>,
        reasonsMap: MutableMap<String, String>,
        explanationsMap: MutableMap<String, List<String>>,
        questionsList: MutableList<String>
    ): Boolean {
        val parsed = CatalogQueryAnalyzer.parseStructuredAiOutput(
            rawOutput = rawOutput,
            validProducts = validProducts,
            catalog = catalog
        )
        if (parsed == null) {
            Log.w(TAG, "Không parse được JSON hợp lệ từ Gemini (độ dài=${rawOutput.length})")
            return false
        }
        outReply(parsed.reply)
        recommendedIds.addAll(parsed.recommendedProductIds)
        reasonsMap.putAll(parsed.recommendationReasons)
        explanationsMap.putAll(parsed.recommendationExplanations)
        questionsList.addAll(parsed.suggestedQuestions)
        return true
    }

    /**
     * Bộ phân tích Danh mục Thông minh (Smart Catalog Analyzer) - Ủy quyền trực tiếp sang [CatalogQueryAnalyzer]
     */
    internal fun generateSmartCatalogResponse(
        userMessage: Message,
        catalog: List<ProductWithVariants>,
        vouchers: List<Voucher> = emptyList(),
        brands: List<Brand> = emptyList(),
        categories: List<Category> = emptyList(),
        recentMessages: List<Message> = emptyList(),
        verifiedProductContextNote: String = "",
        recommendedIds: MutableList<String>,
        reasonsMap: MutableMap<String, String>,
        explanationsMap: MutableMap<String, List<String>>,
        questionsList: MutableList<String>
    ): String {
        val analysis = CatalogQueryAnalyzer.analyze(
            userMessage = userMessage,
            catalog = catalog,
            vouchers = vouchers,
            brands = brands,
            categories = categories,
            recentMessages = recentMessages,
            verifiedProductContextNote = verifiedProductContextNote
        )
        recommendedIds.addAll(analysis.recommendedProductIds)
        reasonsMap.putAll(analysis.recommendationReasons)
        explanationsMap.putAll(analysis.recommendationExplanations)
        questionsList.addAll(analysis.suggestedQuestions)
        return analysis.reply
    }

    /**
     * Thử lại một yêu cầu AI bị FAILED mà KHÔNG tạo thêm tin nhắn User mới
     */
    suspend fun retryAiResponse(
        chatId: String,
        aiMessageId: String,
        userMessage: Message,
        recentMessages: List<Message>
    ) {
        updateMessage(chatId, aiMessageId, mapOf("sendStatus" to "PROCESSING", "content" to ""))

        try {
            val catalog = fetchCatalogWithVariants()
            val vouchers = fetchActiveVouchersSafely()
            val brands = fetchActiveBrandsSafely()
            val categories = fetchActiveCategoriesSafely()
            val verifiedProductContextNote = buildVerifiedProductContextNote(userMessage)
            val windowMessages = recentMessages
                .filter { it.messageId != aiMessageId && it.messageId != userMessage.messageId }
                .takeLast(12)

            val finalResult = evaluateAiConsultation(
                userMessage = userMessage,
                windowMessages = windowMessages,
                catalog = catalog,
                vouchers = vouchers,
                brands = brands,
                categories = categories,
                verifiedProductContextNote = verifiedProductContextNote
            )

            updateMessage(
                chatId,
                aiMessageId,
                mapOf(
                    "content" to finalResult.reply,
                    "sendStatus" to "COMPLETED",
                    "eventCode" to finalResult.eventCode,
                    "recommendedProductIds" to finalResult.recommendedProductIds,
                    "recommendationReasons" to finalResult.recommendationReasons,
                    "recommendationExplanations" to finalResult.recommendationExplanations,
                    "suggestedQuestions" to finalResult.suggestedQuestions
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "Lỗi khi thử lại phản hồi AI", e)
            updateMessage(
                chatId,
                aiMessageId,
                mapOf(
                    "content" to "Rất tiếc, không thể kết nối lại. Vui lòng thử lại sau.",
                    "sendStatus" to "FAILED"
                )
            )
        }
    }

    /**
     * Hủy mọi tin nhắn AI đang ở trạng thái PROCESSING khi khách chuyển sang Nhân viên
     */
    suspend fun cancelPendingAiMessages(chatId: String) {
        try {
            val snap = db.collection("chats").document(chatId)
                .collection("messages")
                .whereEqualTo("sendStatus", "PROCESSING")
                .get()
                .await()
            for (doc in snap.documents) {
                doc.reference.update("sendStatus", "CANCELLED").await()
            }
        } catch (_: Exception) {}
    }

    /**
     * Khách hàng yêu cầu chuyển sang Nhân viên hỗ trợ (Tạo supportRequests và đưa vào hàng chờ WAITING).
     * Chống tạo trùng yêu cầu nếu đã đang ở trạng thái WAITING.
     */
    suspend fun requestHumanSupport(
        chatId: String,
        userId: String,
        customerName: String,
        customerEmail: String,
        previewMessage: String
    ): Result<String> {
        return try {
            val chatRef = db.collection("chats").document(chatId)
            val chatSnap = chatRef.get().await()
            val currentMode = chatSnap.getString("mode") ?: "AI"
            val currentStatus = chatSnap.getString("status") ?: "ACTIVE"
            val existingReqId = chatSnap.getString("currentRequestId")

            // Nếu đã đang chờ nhân viên rồi thì không tạo thêm yêu cầu trùng lặp
            if (currentMode == "HUMAN" && currentStatus == "WAITING" && !existingReqId.isNullOrEmpty()) {
                return Result.success(existingReqId)
            }

            // Hủy các tin nhắn AI đang xử lý dở (nếu có)
            cancelPendingAiMessages(chatId)

            val requestId = UUID.randomUUID().toString()
            val request = SupportRequest(
                requestId = requestId,
                chatId = chatId,
                userId = userId,
                customerName = customerName.ifBlank { "Khách hàng" },
                customerEmail = customerEmail,
                status = "WAITING",
                topic = "Tư vấn sản phẩm & Hỗ trợ khách hàng",
                previewMessage = previewMessage.ifBlank { "Khách hàng yêu cầu gặp nhân viên tư vấn" },
                createdAt = Timestamp.now()
            )

            // Lưu supportRequest
            db.collection("supportRequests").document(requestId).set(request).await()

            // Cập nhật trạng thái Chat sang HUMAN + WAITING
            chatRef.update(
                mapOf(
                    "mode" to "HUMAN",
                    "status" to "WAITING",
                    "currentRequestId" to requestId,
                    "updatedAt" to Timestamp.now()
                )
            ).await()

            // Ghi tin nhắn hệ thống thông báo
            val systemMsg = Message(
                messageId = UUID.randomUUID().toString(),
                senderType = "SYSTEM",
                content = "Yêu cầu của bạn đã được chuyển đến bộ phận hỗ trợ khách hàng. Vui lòng đợi nhân viên tiếp nhận...",
                messageType = "SYSTEM",
                eventCode = "HANDOFF_REQUESTED",
                sendStatus = "COMPLETED",
                createdAt = Timestamp.now()
            )
            sendMessage(chatId, systemMsg)

            // Đẩy Thông báo màn hình tới toàn bộ nhóm Nhân viên CSKH (`role_support`)
            PushDispatchClient.pushToTopic(
                topic = FcmTokenManager.TOPIC_ROLE_SUPPORT,
                title = "Yêu cầu hỗ trợ mới: ${customerName.ifBlank { "Khách hàng" }}",
                body = previewMessage.ifBlank { "Khách hàng đang chờ nhân viên tiếp nhận tư vấn" },
                type = "SUPPORT_WAITING",
                targetRole = "SUPPORT",
                referenceId = requestId,
                chatId = chatId,
                notificationId = "support_wait_$requestId"
            )

            Result.success(requestId)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Khách hàng hủy yêu cầu gặp nhân viên khi đang chờ (WAITING) -> Quay lại AI
     */
    suspend fun cancelSupportRequestAndReturnToAI(chatId: String, requestId: String?): Result<Unit> {
        return try {
            if (!requestId.isNullOrEmpty()) {
                try {
                    db.collection("supportRequests").document(requestId).update(
                        mapOf(
                            "status" to "CANCELLED",
                            "closedAt" to Timestamp.now()
                        )
                    ).await()
                } catch (_: Exception) {}
            }

            db.collection("chats").document(chatId).update(
                mapOf(
                    "mode" to "AI",
                    "status" to "ACTIVE",
                    "assignedStaffId" to null,
                    "assignedStaffName" to null,
                    "currentRequestId" to null,
                    "isStaffTyping" to false,
                    "updatedAt" to Timestamp.now()
                )
            ).await()

            val systemMsg = Message(
                messageId = UUID.randomUUID().toString(),
                senderType = "SYSTEM",
                content = "Đã hủy yêu cầu gặp nhân viên. SoleSense AI tiếp tục hỗ trợ bạn.",
                messageType = "SYSTEM",
                eventCode = "RETURNED_TO_AI",
                sendStatus = "COMPLETED",
                createdAt = Timestamp.now()
            )
            sendMessage(chatId, systemMsg)

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Khách hàng quay lại AI khi nhân viên đã tiếp nhận (ASSIGNED)
     */
    suspend fun returnToAIFromAssigned(chatId: String, requestId: String?): Result<Unit> {
        return try {
            if (!requestId.isNullOrEmpty()) {
                try {
                    db.collection("supportRequests").document(requestId).update(
                        mapOf(
                            "status" to "RESOLVED",
                            "resolvedAt" to Timestamp.now()
                        )
                    ).await()
                } catch (_: Exception) {}
            }

            db.collection("chats").document(chatId).update(
                mapOf(
                    "mode" to "AI",
                    "status" to "ACTIVE",
                    "assignedStaffId" to null,
                    "assignedStaffName" to null,
                    "currentRequestId" to null,
                    "isStaffTyping" to false,
                    "updatedAt" to Timestamp.now()
                )
            ).await()

            val systemMsg = Message(
                messageId = UUID.randomUUID().toString(),
                senderType = "SYSTEM",
                content = "Cuộc trò chuyện với nhân viên đã tạm kết thúc. SoleSense AI tiếp tục tư vấn cho bạn.",
                messageType = "SYSTEM",
                eventCode = "RETURNED_TO_AI",
                sendStatus = "COMPLETED",
                createdAt = Timestamp.now()
            )
            sendMessage(chatId, systemMsg)

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Nhân viên nhận yêu cầu hỗ trợ (Sử dụng Transaction để bảo đảm chống race condition)
     */
    suspend fun staffAssignTicketTransaction(
        requestId: String,
        staffId: String,
        staffName: String
    ): Result<Unit> {
        return try {
            val reqRef = db.collection("supportRequests").document(requestId)

            db.runTransaction { transaction ->
                val snapshot = transaction.get(reqRef)
                val currentStatus = snapshot.getString("status") ?: ""
                val currentAssigned = snapshot.getString("assignedStaffId")
                val chatId = snapshot.getString("chatId") ?: ""

                if (currentStatus != "WAITING" || !currentAssigned.isNullOrEmpty()) {
                    throw IllegalStateException("Yêu cầu này đã được tiếp nhận bởi nhân viên khác hoặc đã hủy!")
                }

                transaction.update(
                    reqRef,
                    mapOf(
                        "status" to "ASSIGNED",
                        "assignedStaffId" to staffId,
                        "assignedStaffName" to staffName,
                        "assignedAt" to Timestamp.now(),
                        "lastStaffActivityAt" to Timestamp.now()
                    )
                )

                if (chatId.isNotEmpty()) {
                    val chatRef = db.collection("chats").document(chatId)
                    transaction.update(
                        chatRef,
                        mapOf(
                            "mode" to "HUMAN",
                            "status" to "ASSIGNED",
                            "assignedStaffId" to staffId,
                            "assignedStaffName" to staffName,
                            "updatedAt" to Timestamp.now()
                        )
                    )
                }
            }.await()

            val ticketDoc = reqRef.get().await()
            val chatId = ticketDoc.getString("chatId") ?: ""
            if (chatId.isNotEmpty()) {
                val sysMsg = Message(
                    messageId = UUID.randomUUID().toString(),
                    senderType = "SYSTEM",
                    content = "Nhân viên $staffName đã tiếp nhận hỗ trợ và sẽ trao đổi cùng bạn.",
                    messageType = "SYSTEM",
                    eventCode = "HANDOFF_ACCEPTED",
                    sendStatus = "COMPLETED",
                    createdAt = Timestamp.now()
                )
                sendMessage(chatId, sysMsg)

                // Báo về màn hình Khách hàng khi nhân viên đã tiếp nhận phiếu
                val customerUid = chatId.removePrefix("chat_")
                if (customerUid.isNotBlank()) {
                    PushDispatchClient.pushToUser(
                        targetUserId = customerUid,
                        title = "Nhân viên đã tiếp nhận hỗ trợ",
                        body = "Chuyên viên $staffName đã tham gia phòng chat để hỗ trợ bạn.",
                        type = "CHAT",
                        targetRole = "CUSTOMER",
                        referenceId = requestId,
                        chatId = chatId,
                        notificationId = "handoff_accepted_$requestId"
                    )
                }
            }

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Nhân viên hoàn thành và đóng phiên hỗ trợ
     */
    suspend fun staffResolveTicket(requestId: String, chatId: String): Result<Unit> {
        return try {
            if (requestId.isNotEmpty()) {
                try {
                    db.collection("supportRequests").document(requestId).update(
                        mapOf(
                            "status" to "RESOLVED",
                            "resolvedAt" to Timestamp.now(),
                            "closedAt" to Timestamp.now()
                        )
                    ).await()
                } catch (_: Exception) {}
            }

            db.collection("chats").document(chatId).update(
                mapOf(
                    "mode" to "AI",
                    "status" to "ACTIVE",
                    "assignedStaffId" to null,
                    "assignedStaffName" to null,
                    "currentRequestId" to null,
                    "isStaffTyping" to false,
                    "updatedAt" to Timestamp.now()
                )
            ).await()

            val sysMsg = Message(
                messageId = UUID.randomUUID().toString(),
                senderType = "SYSTEM",
                content = "Nhân viên đã hoàn tất hỗ trợ. Bạn có thể đánh giá phiên hỗ trợ hoặc tiếp tục hỏi SoleSense AI.",
                messageType = "SYSTEM",
                eventCode = "RESOLVED",
                sendStatus = "COMPLETED",
                createdAt = Timestamp.now()
            )
            sendMessage(chatId, sysMsg)

            // Thông báo về màn hình Khách hàng khi phiên hỗ trợ đã hoàn tất
            val customerUid = chatId.removePrefix("chat_")
            if (customerUid.isNotBlank()) {
                PushDispatchClient.pushToUser(
                    targetUserId = customerUid,
                    title = "Phiên hỗ trợ đã hoàn tất",
                    body = "Chuyên viên SoleSense đã kết thúc phiên hỗ trợ. Bạn có thể đánh giá chất lượng dịch vụ ngay!",
                    type = "CHAT",
                    targetRole = "CUSTOMER",
                    referenceId = requestId,
                    chatId = chatId,
                    notificationId = "handoff_resolved_$requestId"
                )
            }

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Cập nhật trạng thái đang gõ phím
     */
    suspend fun setTypingStatus(chatId: String, isStaff: Boolean, isTyping: Boolean) {
        val field = if (isStaff) "isStaffTyping" else "isUserTyping"
        try {
            db.collection("chats").document(chatId).update(field, isTyping).await()
        } catch (_: Exception) {}
    }

    /**
     * Lắng nghe danh sách ticket đang chờ (WAITING) cho SupportDashboardScreen
     */
    fun getWaitingSupportRequestsFlow(): Flow<List<SupportRequest>> = callbackFlow {
        val listener = db.collection("supportRequests")
            .whereEqualTo("status", "WAITING")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = snapshot?.toObjects(SupportRequest::class.java)
                    ?.sortedByDescending { it.createdAt.seconds }
                    ?: emptyList()
                trySend(list)
            }
        awaitClose { listener.remove() }
    }

    /**
     * Lắng nghe danh sách ticket đang được nhân viên phụ trách (ASSIGNED) để nhân viên có thể mở lại chat bất kỳ lúc nào
     */
    fun getAssignedSupportRequestsFlow(staffId: String): Flow<List<SupportRequest>> = callbackFlow {
        val listener = db.collection("supportRequests")
            .whereEqualTo("status", "ASSIGNED")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = snapshot?.toObjects(SupportRequest::class.java)
                    ?.filter { staffId.isEmpty() || it.assignedStaffId == staffId }
                    ?.sortedByDescending { it.assignedAt?.seconds ?: it.createdAt.seconds }
                    ?: emptyList()
                trySend(list)
            }
        awaitClose { listener.remove() }
    }

    /**
     * Lắng nghe danh sách ticket đã hoàn tất (RESOLVED) cho Tab Lịch sử trên SupportDashboardScreen
     */
    fun getResolvedSupportRequestsFlow(): Flow<List<SupportRequest>> = callbackFlow {
        val listener = db.collection("supportRequests")
            .whereEqualTo("status", "RESOLVED")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = snapshot?.toObjects(SupportRequest::class.java)
                    ?.sortedByDescending { it.resolvedAt?.seconds ?: it.createdAt.seconds }
                    ?: emptyList()
                trySend(list)
            }
        awaitClose { listener.remove() }
    }

    /**
     * Nhân viên bàn giao / trả cuộc hội thoại về lại hàng chờ WAITING cho nhân viên khác tiếp nhận
     */
    suspend fun staffReleaseTicketToWaiting(
        requestId: String,
        chatId: String,
        staffName: String
    ): Result<Unit> {
        return try {
            val now = Timestamp.now()
            val batch = db.batch()
            if (requestId.isNotBlank()) {
                val reqRef = db.collection("supportRequests").document(requestId)
                batch.update(
                    reqRef,
                    mapOf(
                        "status" to "WAITING",
                        "assignedStaffId" to null,
                        "assignedStaffName" to null,
                        "lastStaffActivityAt" to now
                    )
                )
            }
            val chatRef = db.collection("chats").document(chatId)
            batch.update(
                chatRef,
                mapOf(
                    "mode" to "HUMAN",
                    "status" to "WAITING",
                    "assignedStaffId" to null,
                    "assignedStaffName" to null,
                    "isStaffTyping" to false,
                    "updatedAt" to now
                )
            )
            val sysMsgRef = chatRef.collection("messages").document()
            val sysMsg = Message(
                messageId = sysMsgRef.id,
                senderId = "SYSTEM",
                senderType = "SYSTEM",
                messageType = "SYSTEM",
                content = "Nhân viên $staffName đã bàn giao yêu cầu hỗ trợ về hàng chờ để chuyên viên khác tiếp tục phục vụ bạn.",
                sendStatus = "COMPLETED",
                createdAt = now
            )
            batch.set(sysMsgRef, sysMsg)
            batch.commit().await()

            // Báo tới toàn bộ nhóm CSKH khi có phiếu được bàn giao về lại hàng chờ
            PushDispatchClient.pushToTopic(
                topic = FcmTokenManager.TOPIC_ROLE_SUPPORT,
                title = "Phiếu hỗ trợ vừa được bàn giao về hàng chờ",
                body = "Chuyên viên $staffName đã chuyển lại phiếu cho đồng nghiệp tiếp tục hỗ trợ khách hàng.",
                type = "SUPPORT_WAITING",
                targetRole = "SUPPORT",
                referenceId = requestId,
                chatId = chatId,
                notificationId = "support_release_$requestId"
            )

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun formatVnd(amount: Double): String {
        return NumberFormat.getInstance(Locale.forLanguageTag("vi-VN")).format(amount.toLong()) + "đ"
    }
}
