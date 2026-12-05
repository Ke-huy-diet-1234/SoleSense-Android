package com.example.solesense.repository

import com.example.solesense.model.order.Order
import com.example.solesense.model.support.Notification
import com.example.solesense.model.support.NotificationCampaign
import com.example.solesense.push.FcmTokenManager
import com.example.solesense.push.PushDispatchClient
import com.example.solesense.utils.CampaignEligibilityRules
import com.example.solesense.utils.UserSessionManager
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.text.NumberFormat
import java.util.Locale

class NotificationRepository {
    private val db = FirebaseFirestore.getInstance()
    private val auth = FirebaseAuth.getInstance()

    companion object {
        private val _unreadCount = MutableStateFlow(0)
        val unreadCount: StateFlow<Int> = _unreadCount.asStateFlow()

        fun updateUnreadCount(count: Int) {
            _unreadCount.value = count.coerceAtLeast(0)
        }
    }

    fun getCurrentUserId(): String? {
        return auth.currentUser?.uid ?: UserSessionManager.getActiveUserId()
    }

    /**
     * Lắng nghe Realtime danh sách thông báo của người dùng (kết hợp thông báo cá nhân + chiến dịch toàn sàn)
     */
    fun observeUserNotifications(userId: String): Flow<List<Notification>> = callbackFlow {
        if (userId.isBlank()) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }

        val listener = db.collection("notifications")
            .whereEqualTo("userId", userId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) return@addSnapshotListener
                val list = snapshot?.documents?.mapNotNull { doc ->
                    val n = doc.toObject(Notification::class.java) ?: return@mapNotNull null
                    val explicitRead = doc.getBoolean("isRead") ?: doc.getBoolean("read") ?: n.isRead
                    n.copy(notificationId = doc.id, isRead = explicitRead)
                }.orEmpty().sortedByDescending { it.createdAt.seconds }

                _unreadCount.value = list.count { !it.isRead }
                trySend(list)
            }

        awaitClose { listener.remove() }
    }

    /**
     * Lấy danh sách thông báo cho người dùng (kèm khởi tạo thông báo chào mừng & khuyến mãi nếu tài khoản mới chưa có thông báo)
     */
    suspend fun getUserNotifications(userId: String): Result<List<Notification>> {
        if (userId.isBlank()) return Result.success(emptyList())
        return try {
            val snap = db.collection("notifications")
                .whereEqualTo("userId", userId)
                .get()
                .await()

            var list = snap.documents.mapNotNull { doc ->
                val n = doc.toObject(Notification::class.java) ?: return@mapNotNull null
                val explicitRead = doc.getBoolean("isRead") ?: doc.getBoolean("read") ?: n.isRead
                n.copy(notificationId = doc.id, isRead = explicitRead)
            }.toMutableList()

            // Đồng bộ thêm các chiến dịch thông báo chung (notification_campaigns) mà Admin đã phát hành
            val campaignsSnap = try {
                db.collection("notification_campaigns")
                    .whereEqualTo("status", "SENT")
                    .get()
                    .await()
            } catch (_: Exception) { null }

            if (campaignsSnap != null) {
                val activeCampaigns = campaignsSnap.documents.mapNotNull { cDoc ->
                    cDoc.toObject(NotificationCampaign::class.java)?.copy(campaignId = cDoc.id)
                }
                val activeCampaignMap = activeCampaigns.associateBy { it.campaignId }

                // Lấy mốc thời gian tạo tài khoản thực tế để không gửi hồi tố chiến dịch cũ cho tài khoản mới đăng ký
                val userCreatedAtMillis: Long? = try {
                    db.collection("users").document(userId).get().await()
                        .getTimestamp("createdAt")?.toDate()?.time
                        ?: auth.currentUser?.takeIf { it.uid == userId }?.metadata?.creationTimestamp
                } catch (_: Exception) {
                    auth.currentUser?.takeIf { it.uid == userId }?.metadata?.creationTimestamp
                }

                // Kiểm tra khách mới (chưa có đơn hàng hợp lệ) nếu có chiến dịch nhắm riêng NEW_CUSTOMER
                val hasNewCustomerCampaign = activeCampaigns.any {
                    it.targetType.equals("NEW_CUSTOMER", ignoreCase = true)
                } || list.any { it.category.equals("CAMPAIGN", ignoreCase = true) }

                val isNewCustomer = if (hasNewCustomerCampaign) {
                    try {
                        val ordersSnap = db.collection("orders")
                            .whereEqualTo("userId", userId)
                            .get()
                            .await()
                        ordersSnap.documents.none { doc ->
                            (doc.getString("orderStatus") ?: "").uppercase() != "CANCELLED"
                        }
                    } catch (_: Exception) {
                        false
                    }
                } else {
                    true
                }

                // Lọc bỏ ngay các thông báo chiến dịch đã bị Admin xóa hoặc phát hành trước khi khách đăng ký
                list = list.filter { notif ->
                    CampaignEligibilityRules.shouldKeepSyncedCampaignNotification(
                        category = notif.category,
                        referenceId = notif.referenceId,
                        activeSentCampaignsById = activeCampaignMap,
                        userCreatedAtMillis = userCreatedAtMillis,
                        isNewCustomer = isNewCustomer
                    )
                }.toMutableList()

                activeCampaigns.forEach { camp ->
                    val campTimeMillis = (camp.sentAt ?: camp.createdAt).toDate().time
                    val isEligible = CampaignEligibilityRules.isCampaignEligibleForUser(
                        status = camp.status,
                        targetType = camp.targetType,
                        campaignTimeMillis = campTimeMillis,
                        userCreatedAtMillis = userCreatedAtMillis,
                        isNewCustomer = isNewCustomer
                    )
                    if (!isEligible) return@forEach

                    val notifId = "camp_${userId}_${camp.campaignId}"
                    if (list.none { it.notificationId == notifId }) {
                        val campaignNotif = Notification(
                            notificationId = notifId,
                            userId = userId,
                            title = camp.title,
                            content = camp.content,
                            type = camp.type,
                            category = "CAMPAIGN",
                            referenceId = camp.campaignId,
                            referenceType = camp.type,
                            imageUrl = camp.imageUrl,
                            isRead = false,
                            createdAt = camp.sentAt ?: camp.createdAt
                        )
                        try {
                            db.collection("notifications").document(notifId).set(campaignNotif).await()
                        } catch (_: Exception) {}
                        list.add(campaignNotif)
                    }
                }
            }

            if (list.isEmpty()) {
                val seedNotifs = seedInitialUserNotifications(userId)
                list.addAll(seedNotifs)
            }

            val sorted = list.sortedByDescending { it.createdAt.seconds }
            _unreadCount.value = sorted.count { !it.isRead }
            Result.success(sorted)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun seedInitialUserNotifications(userId: String): List<Notification> {
        val now = Timestamp.now()
        val welcomeId = "notif_${userId}_welcome"
        val promoId = "notif_${userId}_sole200"
        val list = listOf(
            Notification(
                notificationId = promoId,
                userId = userId,
                title = "Voucher mới dành riêng cho bạn",
                content = "Nhập mã SOLE200 để được giảm ngay 200.000đ cho đơn hàng từ 1.000.000đ!",
                type = "PROMOTION",
                category = "VOUCHER_NEW",
                referenceId = "SOLE200",
                referenceType = "VOUCHER",
                isRead = false,
                createdAt = now
            ),
            Notification(
                notificationId = welcomeId,
                userId = userId,
                title = "Chào mừng bạn đến với SoleSense",
                content = "Khám phá bộ sưu tập giày thể thao chính hãng tích hợp AI tư vấn chọn size chuẩn xác.",
                type = "SYSTEM",
                category = "SYSTEM_WELCOME",
                referenceId = null,
                referenceType = "SYSTEM",
                isRead = false,
                createdAt = Timestamp(now.seconds - 120, 0)
            )
        )
        try {
            val batch = db.batch()
            list.forEach { n ->
                batch.set(db.collection("notifications").document(n.notificationId), n)
            }
            batch.commit().await()
        } catch (_: Exception) {}
        return list
    }

    /**
     * Đánh dấu 1 thông báo là đã đọc (Đồng bộ trên mọi thiết bị)
     */
    suspend fun markAsRead(notificationId: String): Result<Unit> {
        if (notificationId.isBlank()) return Result.success(Unit)
        return try {
            val now = Timestamp.now()
            db.collection("notifications")
                .document(notificationId)
                .update(
                    mapOf(
                        "isRead" to true,
                        "read" to true,
                        "readAt" to now
                    )
                ).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Đánh dấu ĐÃ ĐỌC đồng loạt toàn bộ thông báo chưa đọc liên quan tới cùng một đơn hàng (`referenceId == orderId`)
     * bao gồm ORDER, PAYMENT và RETURN bằng Firestore WriteBatch.
     */
    suspend fun markOrderNotificationsAsRead(userId: String, orderId: String): Result<Int> {
        if (userId.isBlank() || orderId.isBlank()) return Result.success(0)
        return try {
            val snap = db.collection("notifications")
                .whereEqualTo("userId", userId)
                .get()
                .await()
            val now = Timestamp.now()
            val batch = db.batch()
            var updatedCount = 0
            var remainingUnread = 0

            for (doc in snap.documents) {
                val isAlreadyRead = doc.getBoolean("isRead") ?: doc.getBoolean("read") ?: false
                val refId = doc.getString("referenceId")
                if (!isAlreadyRead && refId == orderId) {
                    batch.update(
                        doc.reference,
                        mapOf(
                            "isRead" to true,
                            "read" to true,
                            "readAt" to now
                        )
                    )
                    updatedCount++
                } else if (!isAlreadyRead) {
                    remainingUnread++
                }
            }

            if (updatedCount > 0) {
                batch.commit().await()
            }
            _unreadCount.value = remainingUnread.coerceAtLeast(0)
            Result.success(updatedCount)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Đánh dấu tất cả thông báo của người dùng là đã đọc
     */
    suspend fun markAllAsRead(userId: String): Result<Unit> {
        if (userId.isBlank()) return Result.success(Unit)
        return try {
            val snap = db.collection("notifications")
                .whereEqualTo("userId", userId)
                .get()
                .await()
            val now = Timestamp.now()
            val batch = db.batch()
            for (doc in snap.documents) {
                val read = doc.getBoolean("isRead") ?: doc.getBoolean("read") ?: false
                if (!read) {
                    batch.update(
                        doc.reference,
                        mapOf(
                            "isRead" to true,
                            "read" to true,
                            "readAt" to now
                        )
                    )
                }
            }
            batch.commit().await()
            _unreadCount.value = 0
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 1. Tự động phát thông báo khi khách đặt hàng (Chống trùng lặp bằng deterministic ID)
     */
    suspend fun notifyOrderCreated(order: Order, isQrPayment: Boolean) {
        val now = Timestamp.now()
        val numFmt = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"))
        val amountText = "${numFmt.format(order.totalAmount.toLong())}đ"

        val customerDocId = "notif_${order.userId}_${order.orderId}_CREATED"
        val customerNotif = Notification(
            notificationId = customerDocId,
            userId = order.userId,
            title = if (isQrPayment) "Đơn hàng chờ thanh toán QR" else "Đặt hàng thành công",
            content = if (isQrPayment) {
                "Đơn hàng #${order.orderCode} ($amountText) đang được giữ chỗ 5 phút chờ thanh toán VietQR."
            } else {
                "Đơn hàng #${order.orderCode} ($amountText) đã được ghi nhận và đang chờ xác nhận."
            },
            type = if (isQrPayment) "PAYMENT" else "ORDER",
            category = if (isQrPayment) "PAYMENT_PENDING" else "ORDER_CREATED",
            referenceId = order.orderId,
            referenceType = "ORDER",
            isRead = false,
            createdAt = now
        )

        val adminDocId = "notif_ADMIN_${order.orderId}_NEW"
        val adminNotif = Notification(
            notificationId = adminDocId,
            userId = "ADMIN",
            title = if (isQrPayment) "Giao dịch QR mới cần theo dõi" else "Có đơn hàng COD mới",
            content = "Khách hàng ${order.receiverName} vừa đặt đơn #${order.orderCode} trị giá $amountText.",
            type = "ORDER",
            category = "ADMIN_NEW_ORDER",
            referenceId = order.orderId,
            referenceType = "ORDER",
            isRead = false,
            createdAt = now
        )

        try {
            val batch = db.batch()
            batch.set(db.collection("notifications").document(customerDocId), customerNotif)
            batch.set(db.collection("notifications").document(adminDocId), adminNotif)
            batch.commit().await()
        } catch (_: Exception) {}

        // Đẩy Thông báo màn hình (FCM) cho cả Khách hàng (USER) và Quản trị viên (ADMIN)
        PushDispatchClient.pushToUser(
            targetUserId = order.userId,
            title = customerNotif.title,
            body = customerNotif.content,
            type = customerNotif.type,
            targetRole = "CUSTOMER",
            referenceId = order.orderId,
            notificationId = customerDocId
        )
        PushDispatchClient.pushToTopic(
            topic = FcmTokenManager.TOPIC_ROLE_ADMIN,
            title = adminNotif.title,
            body = adminNotif.content,
            type = "ADMIN_ORDER",
            targetRole = "ADMIN",
            referenceId = order.orderId,
            notificationId = adminDocId
        )
    }

    /**
     * 2. Tự động phát thông báo khi Thanh toán QR thành công (Idempotent - Không gửi trùng)
     */
    suspend fun notifyQrPaymentSuccess(order: Order) {
        val now = Timestamp.now()
        val numFmt = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"))
        val amountText = "${numFmt.format(order.totalAmount.toLong())}đ"

        val docId = "notif_${order.userId}_${order.orderId}_QR_PAID"
        val notif = Notification(
            notificationId = docId,
            userId = order.userId,
            title = "Thanh toán QR thành công",
            content = "Bạn đã thanh toán thành công $amountText cho đơn hàng #${order.orderCode}. Cửa hàng đang chuẩn bị giày cho bạn!",
            type = "PAYMENT",
            category = "PAYMENT_SUCCESS",
            referenceId = order.orderId,
            referenceType = "ORDER",
            isRead = false,
            createdAt = now
        )
        try {
            db.collection("notifications").document(docId).set(notif).await()
        } catch (_: Exception) {}

        PushDispatchClient.pushToUser(
            targetUserId = order.userId,
            title = notif.title,
            body = notif.content,
            type = "PAYMENT",
            targetRole = "CUSTOMER",
            referenceId = order.orderId,
            notificationId = docId
        )
    }

    /**
     * 3. Tự động phát thông báo khi trạng thái đơn hàng thay đổi (Chống gửi trùng khi Admin bấm xác nhận nhiều lần)
     */
    suspend fun notifyOrderStatusChanged(order: Order, newStatus: String) {
        val now = Timestamp.now()
        val (title, content) = when (newStatus.uppercase()) {
            "CONFIRMED" -> Pair(
                "Đơn hàng đã được xác nhận",
                "Đơn hàng #${order.orderCode} đã được xác nhận và đang được đóng gói."
            )
            "PACKING" -> Pair(
                "Đơn hàng đang chuẩn bị",
                "Đơn hàng #${order.orderCode} đang được kiểm tra chất lượng và đóng gói tại kho SoleSense."
            )
            "SHIPPING", "IN_DELIVERY" -> Pair(
                "Đơn hàng đang giao",
                "Đơn hàng #${order.orderCode} đã được bàn giao cho đơn vị vận chuyển và đang trên đường giao đến bạn."
            )
            "DELIVERED", "COMPLETED" -> Pair(
                "Giao hàng thành công",
                "Đơn hàng #${order.orderCode} đã giao thành công. Hãy đánh giá sản phẩm để nhận thêm ưu đãi nhé!"
            )
            "CANCELLED" -> Pair(
                "Đơn hàng đã bị hủy",
                "Đơn hàng #${order.orderCode} đã bị hủy. ${order.cancelReason ?: ""}"
            )
            else -> return
        }

        // Deterministic ID theo orderId + newStatus -> Admin bấm nhiều lần cũng chỉ ghi đè 1 document duy nhất, không bị trùng!
        val docId = "notif_${order.userId}_${order.orderId}_STATUS_${newStatus.uppercase()}"
        val notif = Notification(
            notificationId = docId,
            userId = order.userId,
            title = title,
            content = content,
            type = "ORDER",
            category = "ORDER_STATUS_${newStatus.uppercase()}",
            referenceId = order.orderId,
            referenceType = "ORDER",
            isRead = false,
            createdAt = now
        )
        try {
            db.collection("notifications").document(docId).set(notif).await()
        } catch (_: Exception) {}

        PushDispatchClient.pushToUser(
            targetUserId = order.userId,
            title = title,
            body = content,
            type = "ORDER",
            targetRole = "CUSTOMER",
            referenceId = order.orderId,
            notificationId = docId
        )
    }

    /**
     * 4. Tự động phát thông báo khi đơn hàng bị hủy (hỗ trợ chi tiết luồng Chờ hoàn tiền cho đơn VietQR đã thanh toán)
     */
    suspend fun notifyOrderCancelled(order: Order, reason: String) {
        val now = Timestamp.now()
        val numFmt = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"))
        val isRefundNeeded = OrderFlowRules.isRefundOrderPendingOrActive(order.paymentStatus) ||
            (order.paymentStatus.uppercase() in setOf("SUCCESS", "PAID") && order.paymentMethod.uppercase() == "QR_CODE")
        val hasReadyBank = order.paymentStatus.uppercase() == "READY_FOR_REFUND" ||
            OrderFlowRules.hasCompleteBankInfo(order.refundBankName, order.refundAccountNumber, order.refundAccountHolder)
        val refundAmt = (if (order.refundAmount > 0.0) order.refundAmount else order.totalAmount).toLong()
        val amountStr = "${numFmt.format(refundAmt)}đ"

        val customerTitle = if (isRefundNeeded) {
            if (hasReadyBank) {
                "Đơn #${order.orderCode} đã hủy • Chờ hoàn tiền $amountStr"
            } else {
                "Đơn #${order.orderCode} đã hủy • Cần bổ sung STK hoàn tiền"
            }
        } else {
            "Đơn hàng đã bị hủy"
        }
        val baseReason = reason.ifBlank { "Đơn hàng #${order.orderCode} đã bị hủy." }
        val customerContent = if (isRefundNeeded) {
            if (hasReadyBank) {
                "$baseReason Cửa hàng đã ghi nhận tài khoản ngân hàng và đang chuẩn bị chuyển khoản hoàn trả $amountStr."
            } else {
                "$baseReason Số tiền $amountStr đang chờ hoàn trả. Vui lòng mở chi tiết đơn hàng để cung cấp số tài khoản ngân hàng nhận hoàn tiền."
            }
        } else {
            baseReason
        }

        val docId = "notif_${order.userId}_${order.orderId}_STATUS_CANCELLED"
        val notif = Notification(
            notificationId = docId,
            userId = order.userId,
            title = customerTitle,
            content = customerContent,
            type = if (isRefundNeeded) "PAYMENT" else "ORDER",
            category = if (isRefundNeeded) "ORDER_REFUND_PENDING" else "ORDER_CANCELLED",
            referenceId = order.orderId,
            referenceType = "ORDER",
            isRead = false,
            createdAt = now
        )
        val adminDocId = "notif_ADMIN_${order.orderId}_CANCELLED"
        val adminTitle = if (isRefundNeeded) {
            "Đơn VietQR đã thanh toán bị hủy (Cần hoàn $amountStr!)"
        } else {
            "Có đơn hàng vừa bị hủy"
        }
        val adminNotif = Notification(
            notificationId = adminDocId,
            userId = "ADMIN",
            title = adminTitle,
            content = if (isRefundNeeded) {
                "Đơn #${order.orderCode} của khách ${order.receiverName} vừa bị hủy ($reason). Trạng thái: Chờ hoàn tiền ($amountStr)."
            } else {
                "Đơn hàng #${order.orderCode} của khách ${order.receiverName} vừa bị hủy ($reason)."
            },
            type = if (isRefundNeeded) "PAYMENT" else "ORDER",
            category = "ADMIN_ORDER_CANCELLED",
            referenceId = order.orderId,
            referenceType = "ORDER",
            isRead = false,
            createdAt = now
        )
        try {
            val batch = db.batch()
            batch.set(db.collection("notifications").document(docId), notif)
            batch.set(db.collection("notifications").document(adminDocId), adminNotif)
            batch.commit().await()
        } catch (_: Exception) {}

        PushDispatchClient.pushToUser(
            targetUserId = order.userId,
            title = notif.title,
            body = notif.content,
            type = notif.type,
            targetRole = "CUSTOMER",
            referenceId = order.orderId,
            notificationId = docId
        )
        PushDispatchClient.pushToTopic(
            topic = FcmTokenManager.TOPIC_ROLE_ADMIN,
            title = adminTitle,
            body = adminNotif.content,
            type = "ADMIN_ORDER",
            targetRole = "ADMIN",
            referenceId = order.orderId,
            notificationId = adminDocId
        )
    }

    /**
     * Phát thông báo cho khách hàng khi ADMIN xác nhận đã chuyển khoản hoàn tiền đơn hủy QR thành công
     */
    suspend fun notifyOrderRefunded(
        order: Order,
        transactionRef: String,
        refundAmount: Double
    ) {
        if (order.userId.isBlank()) return
        val now = Timestamp.now()
        val numFmt = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"))
        val amountText = "${numFmt.format(refundAmount.toLong())}đ"
        val docId = "notif_${order.userId}_${order.orderId}_REFUNDED"
        val title = "Đã hoàn tiền đơn hàng #${order.orderCode}"
        val body = "SoleSense đã hoàn trả thành công $amountText cho đơn hàng #${order.orderCode} (Mã GD: $transactionRef). Bạn có thể xem chi tiết và chứng từ chuyển khoản trong đơn hàng."

        val notif = Notification(
            notificationId = docId,
            userId = order.userId,
            title = title,
            content = body,
            type = "PAYMENT",
            category = "PAYMENT_REFUNDED",
            referenceId = order.orderId,
            referenceType = "ORDER",
            isRead = false,
            createdAt = now
        )
        try {
            db.collection("notifications").document(docId).set(notif).await()
        } catch (_: Exception) {}

        PushDispatchClient.pushToUser(
            targetUserId = order.userId,
            title = title,
            body = body,
            type = "PAYMENT",
            targetRole = "CUSTOMER",
            referenceId = order.orderId,
            notificationId = docId
        )
    }

    /**
     * Báo cho ADMIN biết khi khách hàng vừa bổ sung/cập nhật STK ngân hàng nhận hoàn tiền
     */
    suspend fun notifyRefundBankInfoSubmittedToAdmin(
        orderId: String,
        orderCode: String,
        customerName: String,
        bankName: String,
        accountNumber: String
    ) {
        val now = Timestamp.now()
        val adminDocId = "notif_ADMIN_${orderId}_BANK_INFO"
        val title = "Khách đã gửi STK nhận hoàn tiền (#$orderCode)"
        val body = "Khách $customerName đã cập nhật tài khoản $bankName - $accountNumber cho đơn #$orderCode. Quản trị viên có thể tiến hành hoàn tiền."
        val adminNotif = Notification(
            notificationId = adminDocId,
            userId = "ADMIN",
            title = title,
            content = body,
            type = "PAYMENT",
            category = "ADMIN_REFUND_BANK_INFO",
            referenceId = orderId,
            referenceType = "ORDER",
            isRead = false,
            createdAt = now
        )
        try {
            db.collection("notifications").document(adminDocId).set(adminNotif).await()
        } catch (_: Exception) {}

        PushDispatchClient.pushToTopic(
            topic = FcmTokenManager.TOPIC_ROLE_ADMIN,
            title = title,
            body = body,
            type = "ADMIN_ORDER",
            targetRole = "ADMIN",
            referenceId = orderId,
            notificationId = adminDocId
        )
    }

    /**
     * Cảnh báo tồn kho thấp / hết hàng gửi tới ADMIN ngay sau khi trừ kho
     */
    suspend fun notifyLowStockAlertToAdmin(
        productId: String,
        productName: String,
        variantLabel: String,
        remainingStock: Int
    ) {
        val now = Timestamp.now()
        val isOut = remainingStock <= 0
        val title = if (isOut) "Cảnh báo: Sản phẩm vừa HẾT HÀNG!" else "Cảnh báo tồn kho sắp hết"
        val body = if (isOut) {
            "$productName ($variantLabel) vừa hết sạch tồn kho (0 đôi). Vui lòng nhập hàng bổ sung!"
        } else {
            "$productName ($variantLabel) chỉ còn $remainingStock đôi trong kho."
        }
        val docId = "notif_ADMIN_STOCK_${productId}_${if (isOut) "OUT" else "LOW"}"
        val notif = Notification(
            notificationId = docId,
            userId = "ADMIN",
            title = title,
            content = body,
            type = "SYSTEM",
            category = "ADMIN_LOW_STOCK",
            referenceId = productId,
            referenceType = "PRODUCT",
            isRead = false,
            createdAt = now
        )
        try {
            db.collection("notifications").document(docId).set(notif).await()
        } catch (_: Exception) {}

        PushDispatchClient.pushToTopic(
            topic = FcmTokenManager.TOPIC_ROLE_ADMIN,
            title = title,
            body = body,
            type = "ADMIN_PRODUCT",
            targetRole = "ADMIN",
            referenceId = productId,
            notificationId = docId
        )
    }

    /**
     * Cảnh báo Voucher vừa hết sạch lượt sử dụng gửi tới ADMIN
     */
    suspend fun notifyVoucherExhaustedToAdmin(
        voucherId: String,
        voucherCode: String,
        usageLimit: Int
    ) {
        val now = Timestamp.now()
        val title = "Voucher $voucherCode đã hết lượt!"
        val body = "Mã giảm giá $voucherCode vừa đạt giới hạn $usageLimit/$usageLimit lượt sử dụng."
        val docId = "notif_ADMIN_VOUCHER_${voucherId}_EXHAUSTED"
        val notif = Notification(
            notificationId = docId,
            userId = "ADMIN",
            title = title,
            content = body,
            type = "PROMOTION",
            category = "ADMIN_VOUCHER_EXHAUSTED",
            referenceId = voucherId,
            referenceType = "VOUCHER",
            isRead = false,
            createdAt = now
        )
        try {
            db.collection("notifications").document(docId).set(notif).await()
        } catch (_: Exception) {}

        PushDispatchClient.pushToTopic(
            topic = FcmTokenManager.TOPIC_ROLE_ADMIN,
            title = title,
            body = body,
            type = "ADMIN_VOUCHER",
            targetRole = "ADMIN",
            referenceId = voucherId,
            notificationId = docId
        )
    }

    /**
     * Khách gửi yêu cầu Đổi hàng / Trả hàng -> Báo cho cả ADMIN và SUPPORT
     */
    suspend fun notifyReturnRequestCreated(
        returnId: String,
        orderId: String,
        orderCode: String,
        type: String,
        customerName: String,
        reason: String
    ) {
        val now = Timestamp.now()
        val typeVi = if (type.uppercase() == "EXCHANGE") "đổi hàng" else "trả hàng hoàn tiền"
        val title = "Yêu cầu $typeVi mới (#$orderCode)"
        val body = "Khách hàng $customerName vừa gửi yêu cầu $typeVi: $reason"
        val adminDocId = "notif_ADMIN_RETURN_$returnId"
        val notif = Notification(
            notificationId = adminDocId,
            userId = "ADMIN",
            title = title,
            content = body,
            type = "ORDER",
            category = "ADMIN_RETURN_REQUEST",
            referenceId = orderId,
            referenceType = "ORDER",
            isRead = false,
            createdAt = now
        )
        try {
            db.collection("notifications").document(adminDocId).set(notif).await()
        } catch (_: Exception) {}

        PushDispatchClient.pushToTopic(
            topic = FcmTokenManager.TOPIC_ROLE_ADMIN,
            title = title,
            body = body,
            type = "RETURN_REQUEST",
            targetRole = "ADMIN",
            referenceId = orderId,
            notificationId = adminDocId
        )
        PushDispatchClient.pushToTopic(
            topic = FcmTokenManager.TOPIC_ROLE_SUPPORT,
            title = title,
            body = body,
            type = "RETURN_REQUEST",
            targetRole = "SUPPORT",
            referenceId = orderId,
            notificationId = "support_$adminDocId"
        )
    }

    /**
     * Admin / Support duyệt hoặc từ chối Đổi hàng / Trả hàng -> Báo trực tiếp về màn hình của USER
     * (Tách riêng câu chữ chuẩn mực giữa EXCHANGE và RETURN)
     */
    suspend fun notifyReturnRequestReviewed(
        returnId: String,
        targetUserId: String,
        orderId: String,
        type: String,
        status: String,
        adminNote: String,
        orderCode: String = ""
    ) {
        if (targetUserId.isBlank()) return
        val now = Timestamp.now()
        val isExchange = type.trim().uppercase() == "EXCHANGE"
        val approved = status.trim().uppercase() == "APPROVED"
        val codeSuffix = if (orderCode.isNotBlank()) " (#$orderCode)" else ""

        val title = when {
            isExchange && approved -> "Yêu cầu đổi hàng đã được duyệt$codeSuffix"
            isExchange && !approved -> "Yêu cầu đổi hàng chưa được duyệt$codeSuffix"
            !isExchange && approved -> "Yêu cầu trả hàng hoàn tiền đã được duyệt$codeSuffix"
            else -> "Yêu cầu trả hàng hoàn tiền chưa được duyệt$codeSuffix"
        }

        val defaultBody = when {
            isExchange && approved ->
                "Cửa hàng đã duyệt yêu cầu đổi hàng$codeSuffix và đã giữ sẵn sản phẩm mới cho bạn. Vui lòng đóng gói đôi cũ gửi về kho trong vòng 7 ngày."
            !isExchange && approved ->
                "Cửa hàng đã duyệt yêu cầu trả hàng hoàn tiền$codeSuffix. Vui lòng cập nhật số tài khoản ngân hàng nhận hoàn tiền ngay trên đơn hàng và đóng gói sản phẩm chờ thu hồi."
            else ->
                "Yêu cầu ${if (isExchange) "đổi hàng" else "trả hàng hoàn tiền"}$codeSuffix chưa đủ điều kiện theo chính sách cửa hàng."
        }
        val finalNote = adminNote.trim().ifBlank { defaultBody }

        val docId = "notif_${targetUserId}_RETURN_${returnId}_${status.uppercase()}"
        val notif = Notification(
            notificationId = docId,
            userId = targetUserId,
            title = title,
            content = finalNote,
            type = "ORDER",
            category = "RETURN_${status.uppercase()}",
            referenceId = orderId,
            referenceType = "ORDER",
            isRead = false,
            createdAt = now
        )
        try {
            db.collection("notifications").document(docId).set(notif).await()
        } catch (_: Exception) {}

        PushDispatchClient.pushToUser(
            targetUserId = targetUserId,
            title = title,
            body = finalNote,
            type = "RETURN_REVIEWED",
            targetRole = "CUSTOMER",
            referenceId = orderId,
            notificationId = docId
        )
    }

    /**
     * Thông báo tiến độ các bước xử lý Đổi hàng / Trả hàng hoàn tiền khép kín:
     * INSPECTED_PASSED, INSPECTION_FAILED, AWAITING_BANK_INFO, READY_FOR_REFUND,
     * REFUND_SENT, REFUND_DISPUTED, EXCHANGE_SHIPPING, EXCHANGE_DISPUTED, COMPLETED,
     * EXCHANGE_CONVERTED_TO_RETURN, EXCHANGE_EXPIRED (kèm tương thích ITEM_RECEIVED).
     */
    suspend fun notifyReturnStepUpdated(
        returnId: String,
        targetUserId: String,
        orderId: String,
        orderCode: String = "",
        type: String,
        stepStatus: String,
        note: String = "",
        refundAmount: Double = 0.0,
        transactionRef: String? = null,
        proofImageUrl: String? = null
    ) {
        if (targetUserId.isBlank()) return
        val now = Timestamp.now()
        val numFmt = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"))
        val codeLabel = if (orderCode.isNotBlank()) " (#$orderCode)" else ""
        val isExchange = type.trim().uppercase() == "EXCHANGE"
        val stepUpper = stepStatus.trim().uppercase()

        val (title, defaultBody) = when (stepUpper) {
            "ITEM_RECEIVED", "INSPECTED_PASSED" -> {
                if (isExchange) {
                    "Sản phẩm gửi đổi đạt kiểm định kho$codeLabel" to
                        "Kho SoleSense đã kiểm định đạt sản phẩm gửi đổi$codeLabel và đang chuẩn bị xuất kho giao sản phẩm đổi mới cho bạn."
                } else {
                    "Sản phẩm trả hàng đạt kiểm định kho$codeLabel" to
                        "Kho SoleSense đã kiểm định đạt sản phẩm hoàn trả$codeLabel. Yêu cầu hoàn tiền đang được chuyển tới bộ phận tài chính."
                }
            }
            "INSPECTION_FAILED" -> {
                "Sản phẩm gửi về không đạt kiểm định$codeLabel" to
                    "Qua kiểm định thực tế tại kho, sản phẩm$codeLabel chưa đạt điều kiện ${if (isExchange) "đổi hàng" else "trả hàng"}. Cửa hàng đã đính kèm ảnh kiểm định trong chi tiết đơn và sẽ hoàn trả lại sản phẩm cho bạn."
            }
            "AWAITING_BANK_INFO" -> {
                "Cần bổ sung số tài khoản nhận hoàn tiền$codeLabel" to
                    "Sản phẩm trả hàng$codeLabel đã đạt kiểm định tại kho! Vui lòng mở chi tiết đơn hàng và cung cấp số tài khoản ngân hàng để cửa hàng chuyển khoản hoàn tiền."
            }
            "READY_FOR_REFUND" -> {
                val amtText = if (refundAmount > 0.0) " (${numFmt.format(refundAmount.toLong())}đ)" else ""
                "Đơn trả hàng sẵn sàng hoàn tiền$codeLabel" to
                    "Kho đã kiểm định đạt sản phẩm và ghi nhận đủ thông tin ngân hàng cho đơn$codeLabel$amtText. Quản trị viên sẽ chuyển khoản hoàn tiền trong thời gian sớm nhất."
            }
            "REFUND_SENT" -> {
                val amtText = if (refundAmount > 0.0) "${numFmt.format(refundAmount.toLong())}đ " else ""
                val txText = if (!transactionRef.isNullOrBlank()) " (Mã GD: $transactionRef)" else ""
                "Cửa hàng đã chuyển khoản hoàn tiền$codeLabel" to
                    "SoleSense đã chuyển khoản hoàn trả ${amtText}cho yêu cầu trả hàng$codeLabel$txText kèm ảnh biên lai. Vui lòng kiểm tra tài khoản và bấm xác nhận trên đơn hàng trong vòng 3 ngày."
            }
            "REFUND_DISPUTED" -> {
                "Đã tiếp nhận phản hồi về khoản hoàn tiền$codeLabel" to
                    "Cửa hàng đã ghi nhận phản hồi của bạn về khoản hoàn tiền đơn$codeLabel và tạo phiếu hỗ trợ ưu tiên cao tại phòng Chat CSKH."
            }
            "EXCHANGE_SHIPPING" -> {
                "Đang giao sản phẩm đổi mới$codeLabel" to
                    "Sản phẩm đổi mới$codeLabel đã được xuất kho và đang trên đường giao đến bạn. Khi nhận hàng, vui lòng bấm xác nhận trên đơn hàng nhé!"
            }
            "EXCHANGE_DISPUTED" -> {
                "Đã tiếp nhận phản hồi về sản phẩm đổi$codeLabel" to
                    "Cửa hàng đã ghi nhận phản hồi của bạn về sản phẩm đổi mới của đơn$codeLabel và mở phiếu hỗ trợ ưu tiên cao tại phòng Chat CSKH."
            }
            "EXCHANGE_CONVERTED_TO_RETURN" -> {
                "Chuyển yêu cầu đổi sang trả hàng hoàn tiền$codeLabel" to
                    "Do biến thể muốn đổi hiện đã hết hàng, yêu cầu của đơn$codeLabel đã được chuyển sang trả hàng hoàn tiền và duyệt ngay. Vui lòng mở chi tiết đơn để cung cấp số tài khoản nhận hoàn tiền."
            }
            "EXCHANGE_EXPIRED" -> {
                "Hủy yêu cầu đổi hàng do quá hạn thu hồi$codeLabel" to
                    "Yêu cầu đổi hàng của đơn$codeLabel đã bị hủy do quá thời hạn 7 ngày gửi sản phẩm cũ về kho."
            }
            "COMPLETED" -> {
                if (isExchange) {
                    "Hoàn tất đổi sản phẩm$codeLabel" to
                        "Yêu cầu đổi hàng$codeLabel đã hoàn tất thành công. Bạn có thể đánh giá sản phẩm mới ngay trên đơn hàng!"
                } else {
                    val amtText = if (refundAmount > 0.0) "${numFmt.format(refundAmount.toLong())}đ " else ""
                    val txText = if (!transactionRef.isNullOrBlank()) " (Mã GD: $transactionRef)" else ""
                    "Hoàn tất trả hàng và hoàn tiền$codeLabel" to
                        "Quy trình trả hàng và hoàn tiền ${amtText}cho đơn$codeLabel$txText đã hoàn tất. Cảm ơn bạn đã đồng hành cùng SoleSense!"
                }
            }
            else -> return
        }

        val finalBody = note.trim().ifBlank { defaultBody }
        val paymentSteps = setOf("AWAITING_BANK_INFO", "READY_FOR_REFUND", "REFUND_SENT", "REFUND_DISPUTED")
        val notifType = if (stepUpper in paymentSteps || (stepUpper == "COMPLETED" && !isExchange)) "PAYMENT" else "ORDER"
        val docId = "notif_${targetUserId}_RETURN_${returnId}_$stepUpper"

        val notif = Notification(
            notificationId = docId,
            userId = targetUserId,
            title = title,
            content = finalBody,
            type = notifType,
            category = "RETURN_$stepUpper",
            referenceId = orderId,
            referenceType = "ORDER",
            imageUrl = proofImageUrl?.trim()?.ifBlank { null },
            isRead = false,
            createdAt = now
        )
        try {
            db.collection("notifications").document(docId).set(notif).await()
        } catch (_: Exception) {}

        PushDispatchClient.pushToUser(
            targetUserId = targetUserId,
            title = title,
            body = finalBody,
            type = notifType,
            targetRole = "CUSTOMER",
            referenceId = orderId,
            notificationId = docId
        )

        // Khi đơn trả hàng đã đủ điều kiện hoàn tiền (READY_FOR_REFUND hoặc ITEM_RECEIVED), nhắc ADMIN thực hiện chuyển khoản
        if (stepUpper in setOf("ITEM_RECEIVED", "READY_FOR_REFUND") && !isExchange) {
            val adminDocId = "notif_ADMIN_RETURN_REFUND_$returnId"
            val adminTitle = "Đơn trả hàng sẵn sàng hoàn tiền$codeLabel"
            val adminBody = "Kho đã kiểm định đạt sản phẩm hoàn trả$codeLabel. Quản trị viên vui lòng đối chiếu STK khách hàng và chuyển khoản hoàn tiền kèm biên lai."
            val adminNotif = Notification(
                notificationId = adminDocId,
                userId = "ADMIN",
                title = adminTitle,
                content = adminBody,
                type = "PAYMENT",
                category = "ADMIN_RETURN_REFUND_PENDING",
                referenceId = orderId,
                referenceType = "ORDER",
                isRead = false,
                createdAt = now
            )
            try {
                db.collection("notifications").document(adminDocId).set(adminNotif).await()
            } catch (_: Exception) {}

            PushDispatchClient.pushToTopic(
                topic = FcmTokenManager.TOPIC_ROLE_ADMIN,
                title = adminTitle,
                body = adminBody,
                type = "RETURN_REQUEST",
                targetRole = "ADMIN",
                referenceId = orderId,
                notificationId = adminDocId
            )
        }
    }

    /**
     * Nhắc nhở khách hàng cung cấp số tài khoản ngân hàng để nhận hoàn tiền
     */
    suspend fun notifyCustomerNeedBankInfo(
        targetUserId: String,
        orderId: String,
        orderCode: String,
        refundAmount: Double = 0.0,
        isReturnFlow: Boolean = false
    ) {
        if (targetUserId.isBlank() || orderId.isBlank()) return
        val now = Timestamp.now()
        val numFmt = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"))
        val codeLabel = if (orderCode.isNotBlank()) "#$orderCode" else "#${orderId.take(8)}"
        val amtText = if (refundAmount > 0.0) " (${numFmt.format(refundAmount.toLong())}đ)" else ""
        val flowText = if (isReturnFlow) "yêu cầu trả hàng đơn $codeLabel" else "đơn hàng hủy $codeLabel"

        val title = "Nhắc bổ sung số tài khoản nhận hoàn tiền ($codeLabel)"
        val body = "SoleSense đang chờ số tài khoản ngân hàng của bạn để chuyển khoản hoàn trả$amtText cho $flowText. Vui lòng mở chi tiết đơn hàng để cập nhật ngay nhé!"
        val docId = "notif_${targetUserId}_${orderId}_NEED_BANK_INFO"

        val notif = Notification(
            notificationId = docId,
            userId = targetUserId,
            title = title,
            content = body,
            type = "PAYMENT",
            category = "REFUND_NEED_BANK_INFO",
            referenceId = orderId,
            referenceType = "ORDER",
            isRead = false,
            createdAt = now
        )
        try {
            db.collection("notifications").document(docId).set(notif).await()
        } catch (_: Exception) {}

        PushDispatchClient.pushToUser(
            targetUserId = targetUserId,
            title = title,
            body = body,
            type = "PAYMENT",
            targetRole = "CUSTOMER",
            referenceId = orderId,
            notificationId = "remind_bank_${orderId}_${now.seconds}"
        )
    }

    /**
     * Báo cho khách hàng khi thông tin tài khoản ngân hàng bị sai / ngân hàng từ chối lệnh chuyển tiền
     */
    suspend fun notifyCustomerInvalidBankInfo(
        targetUserId: String,
        orderId: String,
        orderCode: String,
        errorReason: String,
        isReturnFlow: Boolean = false
    ) {
        if (targetUserId.isBlank() || orderId.isBlank()) return
        val now = Timestamp.now()
        val codeLabel = if (orderCode.isNotBlank()) "#$orderCode" else "#${orderId.take(8)}"
        val cleanErr = errorReason.trim().ifBlank { "Số tài khoản hoặc tên chủ tài khoản chưa khớp trên hệ thống ngân hàng." }
        val title = "Cần kiểm tra lại số tài khoản hoàn tiền ($codeLabel)"
        val body = "Cửa hàng chưa thể chuyển khoản hoàn tiền cho đơn $codeLabel: $cleanErr Vui lòng mở chi tiết đơn hàng để kiểm tra và cập nhật lại số tài khoản chính xác."
        val docId = "notif_${targetUserId}_${orderId}_INVALID_BANK_INFO"

        val notif = Notification(
            notificationId = docId,
            userId = targetUserId,
            title = title,
            content = body,
            type = "PAYMENT",
            category = "REFUND_INVALID_BANK_INFO",
            referenceId = orderId,
            referenceType = "ORDER",
            isRead = false,
            createdAt = now
        )
        try {
            db.collection("notifications").document(docId).set(notif).await()
        } catch (_: Exception) {}

        PushDispatchClient.pushToUser(
            targetUserId = targetUserId,
            title = title,
            body = body,
            type = "PAYMENT",
            targetRole = "CUSTOMER",
            referenceId = orderId,
            notificationId = "invalid_bank_${orderId}_${now.seconds}"
        )
    }

    /**
     * Báo cho khách hàng khi ADMIN đã chuyển khoản hoàn tiền đơn hủy VietQR kèm biên lai (REFUND_SENT)
     */
    suspend fun notifyOrderRefundSent(
        order: Order,
        refundAmount: Double,
        transactionRef: String? = null,
        proofImageUrl: String? = null
    ) {
        if (order.userId.isBlank()) return
        val now = Timestamp.now()
        val numFmt = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"))
        val amountText = "${numFmt.format(refundAmount.toLong())}đ"
        val txPart = if (!transactionRef.isNullOrBlank()) " (Mã GD: ${transactionRef.trim()})" else ""
        val docId = "notif_${order.userId}_${order.orderId}_REFUND_SENT"
        val title = "Đã chuyển khoản hoàn tiền đơn #${order.orderCode}"
        val body = "SoleSense đã chuyển khoản hoàn trả $amountText cho đơn hàng #${order.orderCode}$txPart và đính kèm ảnh biên lai. Vui lòng kiểm tra tài khoản và bấm xác nhận nhận tiền trong vòng 3 ngày."

        val notif = Notification(
            notificationId = docId,
            userId = order.userId,
            title = title,
            content = body,
            type = "PAYMENT",
            category = "PAYMENT_REFUND_SENT",
            referenceId = order.orderId,
            referenceType = "ORDER",
            imageUrl = proofImageUrl?.trim()?.ifBlank { null },
            isRead = false,
            createdAt = now
        )
        try {
            db.collection("notifications").document(docId).set(notif).await()
        } catch (_: Exception) {}

        PushDispatchClient.pushToUser(
            targetUserId = order.userId,
            title = title,
            body = body,
            type = "PAYMENT",
            targetRole = "CUSTOMER",
            referenceId = order.orderId,
            notificationId = docId
        )
    }

    /**
     * Báo cho cả SUPPORT và ADMIN khi khách hàng mở khiếu nại hoàn tiền / đổi hàng hoặc hệ thống tạo ticket quá hạn STK
     */
    suspend fun notifyStaffDisputeOpened(
        orderId: String,
        orderCode: String,
        customerName: String,
        disputeType: String, // "REFUND" | "EXCHANGE" | "BANK_ESCALATION"
        reason: String,
        note: String = "",
        chatId: String? = null,
        requestId: String? = null
    ) {
        if (orderId.isBlank()) return
        val now = Timestamp.now()
        val codeLabel = if (orderCode.isNotBlank()) "#$orderCode" else "#${orderId.take(8)}"
        val normDispute = disputeType.trim().uppercase()
        val title = when (normDispute) {
            "EXCHANGE" -> "Khiếu nại đổi hàng cần xử lý gấp ($codeLabel)"
            "BANK_ESCALATION" -> "Đơn chờ hoàn tiền quá hạn thiếu STK ($codeLabel)"
            else -> "Khiếu nại hoàn tiền cần đối soát gấp ($codeLabel)"
        }
        val extraNote = if (note.isNotBlank()) " — Ghi chú: ${note.trim()}" else ""
        val body = "Khách ${customerName.ifBlank { "Khách hàng" }} ($codeLabel): ${reason.trim()}$extraNote"
        val adminDocId = "notif_ADMIN_DISPUTE_${orderId}_$normDispute"

        val adminNotif = Notification(
            notificationId = adminDocId,
            userId = "ADMIN",
            title = title,
            content = body,
            type = if (normDispute == "EXCHANGE") "ORDER" else "PAYMENT",
            category = "ADMIN_DISPUTE_$normDispute",
            referenceId = orderId,
            referenceType = "ORDER",
            isRead = false,
            createdAt = now
        )
        try {
            db.collection("notifications").document(adminDocId).set(adminNotif).await()
        } catch (_: Exception) {}

        PushDispatchClient.pushToTopic(
            topic = FcmTokenManager.TOPIC_ROLE_ADMIN,
            title = title,
            body = body,
            type = "ADMIN_ORDER",
            targetRole = "ADMIN",
            referenceId = orderId,
            chatId = chatId,
            notificationId = "${adminDocId}_${now.seconds}"
        )
        PushDispatchClient.pushToTopic(
            topic = FcmTokenManager.TOPIC_ROLE_SUPPORT,
            title = title,
            body = body,
            type = "SUPPORT_WAITING",
            targetRole = "SUPPORT",
            referenceId = requestId ?: orderId,
            chatId = chatId,
            notificationId = "support_${adminDocId}_${now.seconds}"
        )
    }

    /**
     * Cửa hàng phản hồi đánh giá sản phẩm -> Báo về màn hình USER
     */
    suspend fun notifyStoreRepliedToReview(
        reviewId: String,
        targetUserId: String,
        productId: String,
        storeReply: String
    ) {
        if (targetUserId.isBlank()) return
        val now = Timestamp.now()
        val title = "SoleSense đã phản hồi đánh giá của bạn"
        val docId = "notif_${targetUserId}_REVIEW_REPLY_$reviewId"
        val notif = Notification(
            notificationId = docId,
            userId = targetUserId,
            title = title,
            content = storeReply,
            type = "SYSTEM",
            category = "STORE_REVIEW_REPLY",
            referenceId = productId,
            referenceType = "PRODUCT",
            isRead = false,
            createdAt = now
        )
        try {
            db.collection("notifications").document(docId).set(notif).await()
        } catch (_: Exception) {}

        PushDispatchClient.pushToUser(
            targetUserId = targetUserId,
            title = title,
            body = storeReply,
            type = "PRODUCT_REVIEW",
            targetRole = "CUSTOMER",
            referenceId = productId,
            notificationId = docId
        )
    }

    /**
     * Đánh giá tiêu cực (1-2 sao) -> Cảnh báo ngay cho SUPPORT & ADMIN phản hồi sớm
     */
    suspend fun notifyNegativeReviewToStaff(
        reviewId: String,
        productId: String,
        userName: String,
        rating: Int,
        comment: String
    ) {
        val title = "Cảnh báo đánh giá $rating★ cần phản hồi sớm"
        val body = "$userName vừa đánh giá $rating sao: \"${comment.take(90)}\""
        PushDispatchClient.pushToTopic(
            topic = FcmTokenManager.TOPIC_ROLE_SUPPORT,
            title = title,
            body = body,
            type = "REVIEW_ALERT",
            targetRole = "SUPPORT",
            referenceId = productId,
            notificationId = "support_neg_rev_$reviewId"
        )
        PushDispatchClient.pushToTopic(
            topic = FcmTokenManager.TOPIC_ROLE_ADMIN,
            title = title,
            body = body,
            type = "REVIEW_ALERT",
            targetRole = "ADMIN",
            referenceId = productId,
            notificationId = "admin_neg_rev_$reviewId"
        )
    }

    /**
     * 5. Phía Admin: Lấy danh sách thông báo quản trị & chiến dịch đã gửi
     */
    suspend fun getAdminNotifications(): Result<List<Notification>> {
        return try {
            val snap = db.collection("notifications")
                .whereEqualTo("userId", "ADMIN")
                .get()
                .await()
            val list = snap.documents.mapNotNull { doc ->
                doc.toObject(Notification::class.java)?.copy(notificationId = doc.id)
            }.sortedByDescending { it.createdAt.seconds }
            Result.success(list)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getAllCampaigns(): Result<List<NotificationCampaign>> {
        return try {
            val snap = db.collection("notification_campaigns").get().await()
            val list = snap.documents.mapNotNull { doc ->
                doc.toObject(NotificationCampaign::class.java)?.copy(campaignId = doc.id)
            }.sortedByDescending { it.createdAt.seconds }
            Result.success(list)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Admin tạo chiến dịch thông báo thủ công (Lưu vào notification_campaigns, không ghi tràn lan từng user)
     */
    suspend fun createAndSendCampaign(
        title: String,
        content: String,
        imageUrl: String? = null,
        type: String = "PROMOTION",
        targetType: String = "ALL",
        adminUid: String = "admin"
    ): Result<NotificationCampaign> {
        return try {
            val now = Timestamp.now()
            val docRef = db.collection("notification_campaigns").document()
            val campaign = NotificationCampaign(
                campaignId = docRef.id,
                title = title.trim(),
                content = content.trim(),
                imageUrl = imageUrl?.trim()?.ifBlank { null },
                type = type,
                targetType = targetType,
                status = "SENT",
                createdBy = adminUid,
                createdAt = now,
                sentAt = now
            )
            docRef.set(campaign).await()

            // Đẩy thông báo màn hình (FCM) đúng nhóm đối tượng
            if (targetType.equals("NEW_CUSTOMER", ignoreCase = true)) {
                try {
                    val usersSnap = db.collection("users")
                        .whereEqualTo("role", "CUSTOMER")
                        .get()
                        .await()
                    val ordersSnap = db.collection("orders").get().await()
                    val customersWithActiveOrders = ordersSnap.documents
                        .filter { (it.getString("orderStatus") ?: "").uppercase() != "CANCELLED" }
                        .mapNotNull { it.getString("userId")?.takeIf { uid -> uid.isNotBlank() } }
                        .toSet()

                    usersSnap.documents
                        .filter { (it.getString("status") ?: "ACTIVE").uppercase() != "BLOCKED" }
                        .map { it.id }
                        .filter { uid -> uid !in customersWithActiveOrders }
                        .forEach { targetUid ->
                            PushDispatchClient.pushToUser(
                                targetUserId = targetUid,
                                title = campaign.title,
                                body = campaign.content,
                                type = campaign.type,
                                targetRole = "CUSTOMER",
                                referenceId = campaign.campaignId,
                                notificationId = "camp_${targetUid}_${campaign.campaignId}"
                            )
                        }
                } catch (_: Exception) {}
            } else {
                PushDispatchClient.pushToTopic(
                    topic = FcmTokenManager.TOPIC_ALL_CUSTOMERS,
                    title = campaign.title,
                    body = campaign.content,
                    type = campaign.type,
                    targetRole = "CUSTOMER",
                    referenceId = campaign.campaignId,
                    notificationId = "camp_${campaign.campaignId}"
                )
            }

            Result.success(campaign)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Admin xóa một chiến dịch thông báo đã phát hành:
     * 1. Xóa khỏi `notification_campaigns/{campaignId}` để ngừng gửi cho khách hàng mới/tài khoản chưa nhận.
     * 2. Xóa các bản ghi `notifications` đã đồng bộ của chiến dịch này (cần firestore.rules `allow delete: if isAdmin()`).
     */
    suspend fun deleteCampaign(campaignId: String): Result<Int> {
        if (campaignId.isBlank()) {
            return Result.failure(IllegalArgumentException("Mã chiến dịch không hợp lệ"))
        }
        return try {
            db.collection("notification_campaigns").document(campaignId).delete().await()

            var deletedInboxCount = 0
            try {
                val linkedSnap = db.collection("notifications")
                    .whereEqualTo("referenceId", campaignId)
                    .get()
                    .await()
                val targetDocs = linkedSnap.documents.filter { doc ->
                    val cat = doc.getString("category") ?: ""
                    cat.equals("CAMPAIGN", ignoreCase = true) || doc.id.startsWith("camp_")
                }
                targetDocs.chunked(400).forEach { chunk ->
                    val batch = db.batch()
                    chunk.forEach { batch.delete(it.reference) }
                    batch.commit().await()
                    deletedInboxCount += chunk.size
                }
            } catch (_: Exception) {
                // Kể cả khi Firestore Rules chưa publish `allow delete` trên `notifications`,
                // việc xóa `notification_campaigns/{campaignId}` ở bước 1 vẫn khiến client tự ẩn chiến dịch này.
            }

            Result.success(deletedInboxCount)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
