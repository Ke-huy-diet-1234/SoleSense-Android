package com.example.solesense.ai

import com.example.solesense.model.catalog.Brand
import com.example.solesense.model.catalog.Category
import com.example.solesense.model.catalog.Product
import com.example.solesense.model.catalog.Variant
import com.example.solesense.model.chat.Message
import com.example.solesense.model.order.Voucher
import com.example.solesense.repository.ProductWithVariants
import java.text.Normalizer
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

/**
 * Kết quả phân tích tư vấn từ SoleSense AI (dùng chung cho cả Gemini JSON lẫn Offline Smart Engine).
 */
data class CatalogAnalysisResult(
    val reply: String,
    val recommendedProductIds: List<String> = emptyList(),
    val recommendationReasons: Map<String, String> = emptyMap(),
    val recommendationExplanations: Map<String, List<String>> = emptyMap(),
    val suggestedQuestions: List<String> = emptyList(),
    val eventCode: String? = null
)

enum class BudgetMode {
    UNDER,
    AROUND,
    OVER,
    RANGE
}

data class BudgetConstraint(
    val minVnd: Double? = null,
    val maxVnd: Double? = null,
    val targetVnd: Double? = null,
    val mode: BudgetMode = BudgetMode.AROUND
)

data class FootSizeAdvice(
    val footLengthCm: Double,
    val standardEuSize: String,
    val recommendedEuSize: String,
    val isWideFoot: Boolean,
    val isNarrowFoot: Boolean,
    val guidanceText: String
)

/**
 * Bộ phân tích danh mục & xây dựng ngữ cảnh tư vấn thuần Kotlin (Zero Android/Firebase runtime dependency).
 *
 * Khắc phục triệt để:
 * 1. Lỗi khớp nhầm từ dừng tiếng Việt ("giày", "mẫu", "đôi", "phù", "hợp"...) vào "Giày Ultraboost 5".
 * 2. Lọc đa tiêu chí kết hợp (Danh mục + Thương hiệu + Ngân sách + Size/Chiều dài chân + Mục đích/Đặc tính + Màu sắc).
 * 3. So sánh động BẤT KỲ 2-3 sản phẩm nào theo tên/biệt danh hoặc từ lịch sử hội thoại gần nhất.
 * 4. Quy đổi bảng size EU đầy đủ 36..45 theo cm kèm tư vấn chân bè (+0.5..1 size) và chân thon.
 * 5. Đồng bộ trực tiếp danh sách Voucher đang hoạt động, 7 thương hiệu chính thức và chính sách cửa hàng.
 * 6. Hiểu ngữ cảnh hội thoại nhiều lượt ("đôi đầu tiên", "mẫu thứ 2", "so sánh 2 đôi trên", "còn màu nào khác").
 */
object CatalogQueryAnalyzer {

    val OFFICIAL_BRAND_DISPLAY = linkedMapOf(
        "nike" to "Nike",
        "adidas" to "Adidas",
        "asics" to "ASICS",
        "newbalance" to "New Balance",
        "converse" to "Converse",
        "puma" to "Puma",
        "reebok" to "Reebok"
    )

    val OFFICIAL_CATEGORY_DISPLAY = linkedMapOf(
        "running" to "Giày Chạy Bộ",
        "lifestyle" to "Giày Thời Trang (Lifestyle)",
        "basketball" to "Giày Bóng Rổ",
        "training" to "Giày Tập Luyện (Gym & Training)"
    )

    // Danh sách stop-words tiếng Việt & từ chung ngành giày (có dấu & không dấu) tuyệt đối không dùng làm tên riêng sản phẩm
    private val GENERIC_STOP_WORDS = setOf(
        "giay", "giày", "mau", "mẫu", "màu", "doi", "đôi", "san", "sản", "pham", "phẩm",
        "phu", "phù", "hop", "hợp", "chinh", "chính", "hang", "hãng", "hàng", "the", "thể",
        "thao", "tu", "tư", "van", "vấn", "mua", "tim", "tìm", "kiem", "kiếm", "loai", "loại",
        "nao", "nào", "cho", "cua", "của", "cửa", "cac", "các", "nhung", "những", "gia", "giá",
        "size", "co", "cỡ", "có", "shop", "kho", "con", "còn", "khong", "không", "voi", "với",
        "va", "và", "hay", "hoac", "hoặc", "tot", "tốt", "nhat", "nhất", "dep", "đẹp",
        "xem", "goi", "gợi", "minh", "mình", "ban", "bạn", "bán", "toi", "tôi", "anh", "chi", "chị",
        "em", "oi", "ơi", "nhe", "nhé", "nha", "di", "đi", "chay", "chạy", "bo", "bộ", "tap", "tập",
        "luyen", "luyện", "nam", "nu", "nữ", "unisex", "nguoi", "người", "chan", "chân",
        "duoi", "dưới", "tren", "trên", "tam", "tầm", "khoang", "khoảng", "trieu", "triệu",
        "tram", "trăm", "nghin", "nghìn", "ngan", "ngàn", "dong", "đồng", "vnd",
        "sneaker", "sneakers", "shoe", "shoes", "authentic", "auth", "original", "dong", "dòng",
        "core", "vintage", "canvas", "leather", "mesh", "foam", "prm", "og",
        "white", "black", "grey", "gray", "blue", "navy", "orange", "pink", "red", "silver",
        "trang", "trắng", "den", "đen", "xam", "xám", "xanh", "cam", "hong", "hồng", "do", "đỏ", "bac", "bạc",
        "so", "sanh", "sánh", "khac", "khác", "nhau", "hon", "hơn", "giua", "giữa", "dang", "đang",
        "san", "sẵn", "bao", "nhieu", "nhiêu", "may", "mấy", "re", "rẻ", "dat", "đắt", "cao", "thap", "thấp",
        "mem", "mềm", "em", "êm", "nhe", "nhẹ", "ben", "bền", "on", "ổn", "dinh", "định", "co", "cổ", "dien", "điển",
        "vua", "vừa", "mang", "deo", "đeo", "chon", "chọn", "giup", "giúp", "hoi", "hỏi", "them", "thêm"
    )

    private val BRAND_ALIASES: Map<String, List<String>> = mapOf(
        "nike" to listOf("nike"),
        "adidas" to listOf("adidas", "das"),
        "asics" to listOf("asics", "asic"),
        "newbalance" to listOf("new balance", "newbalance", "new_balance", "nb"),
        "converse" to listOf("converse"),
        "puma" to listOf("puma"),
        "reebok" to listOf("reebok")
    )

    private enum class FeatureTag {
        FLAT_FOOT,
        MARATHON,
        MAX_CUSHION,
        SPEED_CARBON,
        CLASSIC_RETRO,
        DAILY_SCHOOL
    }

    private enum class SortIntent {
        CHEAPEST,
        MOST_EXPENSIVE,
        BEST_SELLER,
        TOP_RATED
    }

    private enum class PolicyTopic {
        EXCHANGE_RETURN,
        PAYMENT_QR,
        SHIPPING
    }

    private data class ColorTarget(
        val labelVi: String,
        val keywordsAscii: List<String>
    )

    private val COLOR_TARGETS = listOf(
        ColorTarget("Trắng", listOf("trang", "white")),
        ColorTarget("Đen", listOf("den", "black")),
        ColorTarget("Xám", listOf("xam", "grey", "gray", "bac")),
        ColorTarget("Xanh", listOf("xanh", "blue", "navy")),
        ColorTarget("Cam", listOf("cam", "orange")),
        ColorTarget("Hồng", listOf("hong", "pink")),
        ColorTarget("Đỏ", listOf("do", "red"))
    )

    // =========================================================================
    // 1. TIỆN ÍCH CHUẨN HÓA CHUỖI, TIỀN TỆ, BẢNG SIZE & NGÂN SÁCH
    // =========================================================================

    fun normalizeAscii(input: String): String {
        val nfd = Normalizer.normalize(input.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return nfd
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace('đ', 'd')
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun formatVnd(amount: Double): String {
        return NumberFormat.getInstance(Locale.forLanguageTag("vi-VN")).format(amount.toLong()) + "đ"
    }

    /**
     * Quy đổi chiều dài bàn chân (cm) sang Size EU (36..45) đồng bộ với SizeGuideBottomSheet của ứng dụng,
     * kết hợp tư vấn form chân bè ngang (+0.5 đến 1 size) hoặc chân thon gọn.
     */
    fun adviseFootSize(
        footLengthCm: Double,
        isWideFoot: Boolean = false,
        isNarrowFoot: Boolean = false
    ): FootSizeAdvice {
        val standardInt = when {
            footLengthCm <= 22.6 -> 36
            footLengthCm <= 23.2 -> 37
            footLengthCm <= 23.9 -> 38
            footLengthCm <= 24.6 -> 39
            footLengthCm <= 25.2 -> 40
            footLengthCm <= 25.8 -> 41
            footLengthCm <= 26.6 -> 42
            footLengthCm <= 27.2 -> 43
            footLengthCm <= 27.8 -> 44
            else -> 45
        }
        val recommendedInt = when {
            isWideFoot -> (standardInt + 1).coerceAtMost(45)
            else -> standardInt
        }
        val cmText = if (footLengthCm % 1.0 == 0.0) {
            footLengthCm.toInt().toString()
        } else {
            String.format(Locale.US, "%.1f", footLengthCm)
        }
        val guidance = when {
            isWideFoot && recommendedInt > standardInt ->
                "Với chiều dài bàn chân **$cmText cm**, cỡ tiêu chuẩn là **Size $standardInt EU**. Do bạn có **bàn chân bè ngang**, mình khuyên nên tăng thêm 0.5 – 1 size lên **Size $recommendedInt EU** để phần mũi và hai bên bàn chân thoải mái, không bị tức khi di chuyển lâu."
            isWideFoot ->
                "Với chiều dài bàn chân **$cmText cm** kèm form **chân bè ngang**, bạn nên chọn **Size $recommendedInt EU** và ưu tiên các dòng thân vải dệt co giãn (Mesh/Primeknit)."
            isNarrowFoot ->
                "Với chiều dài bàn chân **$cmText cm** và form **bàn chân thon/gầy**, bạn hãy giữ đúng **Size $standardInt EU** theo chiều dài mũi chân (không nên lùi size gây kích ngón) và ưu tiên dòng form ôm gọn hoặc thắt dây khóa cổ chân (heel-lock)."
            else ->
                "Với chiều dài bàn chân **$cmText cm**, kích cỡ chuẩn phù hợp nhất với bạn là **Size $standardInt EU** (nếu bàn chân bè ngang hoặc hay mang tất thể thao dày, bạn có thể cân nhắc nhích lên **Size ${(standardInt + 1).coerceAtMost(45)} EU**)."
        }
        return FootSizeAdvice(
            footLengthCm = footLengthCm,
            standardEuSize = standardInt.toString(),
            recommendedEuSize = recommendedInt.toString(),
            isWideFoot = isWideFoot,
            isNarrowFoot = isNarrowFoot,
            guidanceText = guidance
        )
    }

    /**
     * Tách điều kiện ngân sách linh hoạt:
     * - "từ 2 triệu đến 3.5 triệu" / "2tr - 3tr5" -> RANGE
     * - "dưới 3.5 triệu" / "không quá 2tr5" / "tối đa 3tr" -> UNDER
     * - "trên 3.5 triệu" / "từ 3.5 triệu trở lên" -> OVER
     * - "tầm 3 triệu" / "khoảng 2tr5" / "800k" -> AROUND / UNDER
     */
    fun extractBudgetConstraint(rawQuery: String): BudgetConstraint? {
        val qAscii = normalizeAscii(rawQuery)

        // Tránh nhầm số km chạy bộ ("5km - 21km") hoặc cm bàn chân ("25.5cm") hoặc mã giảm giá ("SOLE200")
        val rangeRegex = Regex(
            """(?:tu\s+|khoang\s+)?(\d+(?:[.,]\d+)?)\s*(?:trieu|tr\s*(\d+)?|k|nghin|ngan)?\s*(?:den|-|toi|~)\s*(\d+(?:[.,]\d+)?)\s*(trieu|tr(?:\s*\d+)?|k|nghin|ngan)\b"""
        )
        val rangeMatch = rangeRegex.find(qAscii)
        if (rangeMatch != null) {
            val secondAmount = parseSingleMoneyToken(rangeMatch.groupValues[3], rangeMatch.groupValues[4])
            val firstUnit = if (rawQueryContainsUnitNear(qAscii, rangeMatch.range.first)) {
                extractUnitFromSubmatch(rangeMatch.value)
            } else {
                rangeMatch.groupValues[4]
            }
            val firstSub = rangeMatch.groupValues[2]
            val firstAmount = if (firstSub.isNotEmpty()) {
                (rangeMatch.groupValues[1].toDoubleOrNull() ?: 0.0) * 1_000_000.0 +
                    (firstSub.toDoubleOrNull() ?: 0.0) * 100_000.0
            } else {
                parseSingleMoneyToken(rangeMatch.groupValues[1], firstUnit)
            }
            if (firstAmount != null && secondAmount != null && firstAmount > 0 && secondAmount >= firstAmount) {
                return BudgetConstraint(
                    minVnd = firstAmount,
                    maxVnd = secondAmount,
                    targetVnd = (firstAmount + secondAmount) / 2.0,
                    mode = BudgetMode.RANGE
                )
            }
        }

        val amountVnd = parseFirstMoneyAmount(qAscii) ?: return null
        val isUnder = qAscii.contains("duoi ") ||
            qAscii.contains("khong qua") ||
            qAscii.contains("toi da") ||
            qAscii.contains("nho hon") ||
            qAscii.contains("it hon") ||
            qAscii.contains("tro xuong") ||
            qAscii.contains("do lai") ||
            qAscii.contains("<=") ||
            qAscii.contains("<")
        val isOver = qAscii.contains("tren ") ||
            qAscii.contains("tro len") ||
            qAscii.contains("lon hon") ||
            qAscii.contains("cao hon") ||
            qAscii.contains(">=") ||
            qAscii.contains(">")

        return when {
            isUnder -> BudgetConstraint(maxVnd = amountVnd, targetVnd = amountVnd, mode = BudgetMode.UNDER)
            isOver -> BudgetConstraint(minVnd = amountVnd, targetVnd = amountVnd, mode = BudgetMode.OVER)
            amountVnd < 1_500_000.0 -> BudgetConstraint(maxVnd = amountVnd, targetVnd = amountVnd, mode = BudgetMode.UNDER)
            else -> BudgetConstraint(
                minVnd = null,
                maxVnd = amountVnd + 300_000.0,
                targetVnd = amountVnd,
                mode = BudgetMode.AROUND
            )
        }
    }

    private fun rawQueryContainsUnitNear(qAscii: String, startIdx: Int): Boolean {
        val sub = qAscii.substring(startIdx, minOf(qAscii.length, startIdx + 18))
        return sub.contains("tr") || sub.contains("k ") || sub.contains("nghin") || sub.contains("ngan")
    }

    private fun extractUnitFromSubmatch(text: String): String {
        val left = text.split(Regex("""\b(?:den|toi)\b|-|~""")).firstOrNull().orEmpty()
        return when {
            left.contains("trieu") || left.contains("tr") -> "trieu"
            left.contains("nghin") || left.contains("ngan") || left.contains("k") -> "k"
            else -> "trieu"
        }
    }

    private fun parseSingleMoneyToken(numStr: String, unitStr: String): Double? {
        val u = unitStr.trim()
        val trSubMatch = Regex("""tr\s*(\d+)""").find(u)
        if (trSubMatch != null) {
            val main = numStr.replace(',', '.').toDoubleOrNull() ?: return null
            val sub = trSubMatch.groupValues[1].toDoubleOrNull() ?: 0.0
            val subScale = if (trSubMatch.groupValues[1].length == 1) 100_000.0 else 10_000.0
            return main * 1_000_000.0 + sub * subScale
        }
        val num = numStr.replace(',', '.').toDoubleOrNull() ?: return null
        return when {
            u.startsWith("tr") -> num * 1_000_000.0
            u == "k" || u.startsWith("nghin") || u.startsWith("ngan") -> num * 1_000.0
            else -> num
        }
    }

    private fun parseFirstMoneyAmount(qAscii: String): Double? {
        // 1) "2tr5", "3 tr 2"
        val regexTrLe = Regex("""(?<!\w)(\d+)\s*tr\s*(\d+)(?!\w)""")
        regexTrLe.find(qAscii)?.let { m ->
            val main = m.groupValues[1].toDoubleOrNull() ?: return null
            val subStr = m.groupValues[2]
            val sub = subStr.toDoubleOrNull() ?: 0.0
            val factor = if (subStr.length == 1) 100_000.0 else 10_000.0
            return main * 1_000_000.0 + sub * factor
        }

        // 2) "3.5 triệu", "3,5tr", "2 trieu", "1tr"
        val regexTrieu = Regex("""(?<!\w)(\d+(?:[.,]\d+)?)\s*(?:trieu|tr|cu)(?!\w)""")
        regexTrieu.find(qAscii)?.let { m ->
            val num = m.groupValues[1].replace(',', '.').toDoubleOrNull()
            if (num != null && num in 0.1..50.0) return num * 1_000_000.0
        }

        // 3) "800k", "900 nghin", "500 ngan" (bỏ qua "5k-21k", "10k-42k" cự ly chạy)
        val regexNghin = Regex("""(?<!\w)(\d{3,4})\s*(?:k|nghin|ngan)(?!\w)""")
        regexNghin.find(qAscii)?.let { m ->
            val num = m.groupValues[1].toDoubleOrNull()
            if (num != null && num >= 100.0) return num * 1_000.0
        }

        // 4) "2.500.000đ" hoặc "1500000d"
        val regexFullVnd = Regex("""(?<!\w)(\d{1,2}(?:[.,]\d{3}){2}|\d{6,8})\s*(?:d|dong|vnd)\b""")
        regexFullVnd.find(qAscii)?.let { m ->
            val digits = m.groupValues[1].replace(".", "").replace(",", "").toDoubleOrNull()
            if (digits != null && digits >= 100_000.0) return digits
        }

        return null
    }

    // =========================================================================
    // 2. NHẬN DIỆN TÊN SẢN PHẨM RIÊNG (KHÔNG BAO GIỜ DÍNH STOP-WORD "GIÀY")
    // =========================================================================

    /**
     * Tìm các sản phẩm được khách hàng nhắc đích danh trong câu hỏi theo đúng thứ tự xuất hiện.
     * Loại bỏ hoàn toàn từ dừng ("giày", "mẫu", "đôi"...) và tên thương hiệu đơn lẻ để tránh khớp giả.
     */
    fun findMentionedProducts(
        rawQuery: String,
        catalog: List<ProductWithVariants>
    ): List<ProductWithVariants> {
        val qAscii = normalizeAscii(rawQuery)
        val qNormalizedHyphen = qAscii.replace('-', ' ').replace('.', ' ').replace(Regex("\\s+"), " ").trim()
        if (qNormalizedHyphen.isEmpty()) return emptyList()

        val allBrandWords = BRAND_ALIASES.values.flatten().flatMap { it.split(" ") }.toSet()

        data class Hit(val item: ProductWithVariants, val firstIndex: Int, val matchScore: Int)
        val hits = mutableListOf<Hit>()

        for (item in catalog) {
            val p = item.product
            val aliases = buildDistinctiveAliasesForProduct(p, allBrandWords)
            var bestIdx = Int.MAX_VALUE
            var bestLen = 0
            for (alias in aliases) {
                val pattern = Regex("""(?<![a-z0-9])${Regex.escape(alias)}(?![a-z0-9])""")
                val m = pattern.find(qNormalizedHyphen)
                if (m != null) {
                    if (alias.length > bestLen || (alias.length == bestLen && m.range.first < bestIdx)) {
                        bestLen = alias.length
                        bestIdx = m.range.first
                    }
                }
            }
            if (bestLen > 0 && bestIdx != Int.MAX_VALUE) {
                hits.add(Hit(item, bestIdx, bestLen))
            }
        }

        return hits
            .sortedWith(compareBy<Hit> { it.firstIndex }.thenByDescending { it.matchScore })
            .map { it.item }
            .distinctBy { it.product.productId }
    }

    private fun buildDistinctiveAliasesForProduct(
        product: Product,
        allBrandWords: Set<String>
    ): Set<String> {
        val baseAscii = normalizeAscii(product.name)
        val variantsOfName = listOf(
            baseAscii.replace('-', ' ').replace('.', ' ').replace(Regex("\\s+"), " ").trim(),
            baseAscii.replace(".", "").replace('-', ' ').replace(Regex("\\s+"), " ").trim()
        ).distinct()

        val aliases = linkedSetOf<String>()
        for (rawAscii in variantsOfName) {
            val tokens = rawAscii.split(" ").filter { token ->
                token.isNotBlank() &&
                    token !in GENERIC_STOP_WORDS &&
                    token !in allBrandWords
            }
            if (tokens.isNotEmpty()) {
                val fullModelPhrase = tokens.joinToString(" ")
                if (fullModelPhrase.length >= 3) {
                    aliases.add(fullModelPhrase)
                }
                for (i in 0 until tokens.size - 1) {
                    val pair = "${tokens[i]} ${tokens[i + 1]}"
                    if (pair.length >= 4) aliases.add(pair)
                    val compactPair = "${tokens[i]}${tokens[i + 1]}"
                    if (compactPair.length >= 3 && (tokens[i].length <= 2 || tokens[i + 1].all { it.isDigit() })) {
                        aliases.add(compactPair)
                    }
                }
                for (t in tokens) {
                    val isDistinctiveWord = t.length >= 5 && !t.all { it.isDigit() }
                    val isModelNumberCode = t.length >= 3 && t.any { it.isDigit() }
                    if (isDistinctiveWord || isModelNumberCode) {
                        aliases.add(t)
                        val digitsPrefix = Regex("""^(\d{3,4})[a-z]+\d*$""").find(t)?.groupValues?.get(1)
                        if (digitsPrefix != null) aliases.add(digitsPrefix)
                    }
                }
            }
        }
        return aliases
    }

    // =========================================================================
    // 3. SYSTEM INSTRUCTION MẠNH MẼ CHO GEMINI (0 HALLUCINATION + FEW-SHOT JSON)
    // =========================================================================

    fun buildSystemInstruction(
        catalog: List<ProductWithVariants>,
        vouchers: List<Voucher> = emptyList(),
        brands: List<Brand> = emptyList(),
        categories: List<Category> = emptyList()
    ): String {
        val activeCatalog = catalog.filter { it.product.status != "DISABLED" }
        val activeVouchers = vouchers.filter { it.isCurrentlyActive() }

        val brandNames = if (brands.isNotEmpty()) {
            brands.filter { it.status.equals("ACTIVE", ignoreCase = true) }
                .map { it.name.ifBlank { OFFICIAL_BRAND_DISPLAY[it.brandId.lowercase()] ?: it.brandId } }
                .distinct()
        } else {
            OFFICIAL_BRAND_DISPLAY.values.toList()
        }
        val mergedBrands = (brandNames + OFFICIAL_BRAND_DISPLAY.values).distinct()

        val categoryNames = if (categories.isNotEmpty()) {
            categories.filter { it.status.equals("ACTIVE", ignoreCase = true) }
                .map { "${it.name} (${it.categoryId})" }
                .distinct()
        } else {
            OFFICIAL_CATEGORY_DISPLAY.map { (id, name) -> "$name ($id)" }
        }

        val sb = StringBuilder()
        sb.appendLine("Bạn là **SoleSense AI** – Chuyên gia tư vấn giày thể thao chính hãng tại cửa hàng SoleSense.")
        sb.appendLine("Phong cách: Chuyên nghiệp, súc tích, có cấu trúc gạch đầu dòng dễ đọc, am hiểu công nghệ đệm/form chân và TUYỆT ĐỐI trung thực với dữ liệu hệ thống (0% bịa đặt).")
        sb.appendLine()
        sb.appendLine("=== 1. NGUYÊN TẮC CỐT LÕI & RÀNG BUỘC DỮ LIỆU (GROUNDING RULES) ===")
        sb.appendLine("1. CHỈ tư vấn sản phẩm, mức giá, màu sắc, size tồn kho và mã giảm giá có thật trong dữ liệu thực tế bên dưới. Không bao giờ tự bịa ID sản phẩm, giá bán, tồn kho hay mã voucher.")
        sb.appendLine("2. Khi khách hỏi chung về một danh mục/nhu cầu rộng (VD: \"Các mẫu giày chạy bộ phù hợp\", \"Tư vấn giày đi chơi\"): PHẢI giới thiệu từ **3 đến 4 mẫu tiêu biểu khác nhau**, phân nhóm theo thế mạnh rõ rệt (VD: Êm tối đa/Marathon, Đa năng/Bật nảy tốc độ, Giá tiết kiệm/Bán chạy, Hỗ trợ chân bẹt/Ổn định) kèm giá bán chuẩn, công nghệ đệm và các size đang còn hàng. TUYỆT ĐỐI không chỉ trả về 1 mẫu duy nhất khi kho có nhiều lựa chọn phù hợp.")
        sb.appendLine("3. Kết hợp chính xác nhiều tiêu chí lọc cùng lúc (Danh mục + Thương hiệu + Ngân sách + Size/Chiều dài chân + Đặc tính như chân bẹt/marathon + Màu sắc).")
        sb.appendLine("4. Khi khách hỏi so sánh BẤT KỲ 2-3 đôi giày nào (hoặc \"so sánh 2 đôi trên\"): So sánh trực tiếp đúng các đôi khách nêu dựa trên Giá bán (và mức chênh lệch), Công nghệ đệm, Chất liệu, Mục đích sử dụng, Đánh giá/Lượt bán, Tồn kho size và đưa ra kết luận nên chọn đôi nào theo nhu cầu.")
        sb.appendLine("5. Nếu KHÔNG có sản phẩm nào thỏa mãn đồng thời mọi tiêu chí (VD: ngân sách thấp hơn giá thấp nhất cửa hàng, hoặc size 44 hết hàng): Nêu rõ lý do thực tế và đề xuất nới lỏng điều kiện theo đúng thứ tự ưu tiên: **(1) Giá -> (2) Màu sắc -> (3) Thương hiệu -> (4) Mục đích sử dụng** (kèm gợi ý size lân cận nếu hết size).")
        sb.appendLine("6. Xử lý hội thoại nhiều lượt (Multi-turn): Khi khách hỏi tiếp như \"Đôi đầu tiên còn size 41 không?\", \"So sánh 2 đôi trên\", \"Còn màu nào khác?\", hãy đối chiếu chính xác các sản phẩm vừa gợi ý ở lượt trước.")
        sb.appendLine("7. Câu hỏi ngoài lề (thời tiết, nấu ăn, toán học, chính trị...): Từ chối khéo léo, vui vẻ và dẫn dắt khách quay lại tư vấn giày thể thao tại SoleSense (`recommendations` để mảng rỗng `[]`).")
        sb.appendLine("8. Bảo mật: Không bao giờ hỏi mật khẩu, mã OTP, PIN hoặc số thẻ ngân hàng/CVV của khách.")
        sb.appendLine()
        sb.appendLine("=== 2. BẢNG QUY ĐỔI SIZE GIÀY CHUẨN EU (36 - 45) & TƯ VẤN FORM CHÂN ===")
        sb.appendLine("- 22.0 - 22.6 cm -> Size 36 EU")
        sb.appendLine("- 22.7 - 23.2 cm -> Size 37 EU")
        sb.appendLine("- 23.3 - 23.9 cm -> Size 38 EU (chuẩn 23.5 cm)")
        sb.appendLine("- 24.0 - 24.6 cm -> Size 39 EU (chuẩn 24.5 cm)")
        sb.appendLine("- 24.7 - 25.2 cm -> Size 40 EU (chuẩn 25.0 cm)")
        sb.appendLine("- 25.3 - 25.8 cm -> Size 41 EU (chuẩn 25.5 cm)")
        sb.appendLine("- 25.9 - 26.6 cm -> Size 42 EU (chuẩn 26.0 - 26.5 cm)")
        sb.appendLine("- 26.7 - 27.2 cm -> Size 43 EU (chuẩn 27.0 cm)")
        sb.appendLine("- 27.3 - 27.8 cm -> Size 44 EU (chuẩn 27.5 cm)")
        sb.appendLine("- 27.9 - 28.5+ cm -> Size 45 EU")
        sb.appendLine("- Bàn chân bè ngang (chân bè / mu bàn chân dày / mang tất chạy bộ dày): Khuyên tăng thêm **+0.5 đến +1 size** so với bảng chuẩn và ưu tiên thân giày dệt co giãn (Engineered Mesh, Primeknit, Knit).")
        sb.appendLine("- Bàn chân thon / gầy: Giữ đúng size theo chiều dài bàn chân (true-to-size), ưu tiên dòng ôm gọn hoặc buộc dây khóa cổ chân (heel-lock).")
        sb.appendLine()
        sb.appendLine("=== 3. CHÍNH SÁCH CỬA HÀNG SOLESENSE ===")
        sb.appendLine("- Thanh toán: Hỗ trợ **COD (Thanh toán khi nhận hàng)** và **Chuyển khoản VietQR**. Đơn VietQR được hệ thống **giữ tồn kho & lượt voucher tạm thời trong 5 phút (300 giây)**; quá 5 phút chưa thanh toán hệ thống tự động nhả kho.")
        sb.appendLine("- Vận chuyển: Giao hàng tiêu chuẩn **30.000đ** (dự kiến **2 - 3 ngày**); Giao hàng nhanh / hỏa tốc **60.000đ**.")
        sb.appendLine("- Đổi hàng (Đổi size / màu đồng giá) trong 7 ngày: Miễn phí đổi size hoặc đổi màu cùng mẫu (đồng giá) lần đầu trong vòng 7 ngày kể từ khi nhận hàng (yêu cầu chụp 2 - 5 ảnh thân giày & mặt dưới đế giày chưa mòn, còn tem hộp). Khi duyệt, kho tự động giữ sẵn đôi mới trong 7 ngày chờ thu hồi đôi cũ; muốn đổi sang mẫu giày khác hoặc chênh lệch giá thì chọn Trả hàng hoàn tiền và đặt đơn mới.")
        sb.appendLine("- Trả hàng & Hoàn tiền (7 ngày): Áp dụng khi sản phẩm lỗi NSX, giao sai mẫu, hư hỏng vận chuyển, khác mô tả hoặc hết size thay thế (chụp 2 - 5 ảnh giày bao gồm mặt đế). Chưa cần nhập STK lúc gửi yêu cầu; ngay sau khi cửa hàng duyệt, bạn cung cấp STK ngân hàng trên chi tiết đơn. Khi kho kiểm định đạt, Admin chuyển khoản đính kèm ảnh biên lai bắt buộc và chờ bạn xác nhận đã nhận tiền (tự động hoàn tất sau 3 ngày nếu không có khiếu nại). Đơn gộp nhiều sản phẩm có voucher được hoàn theo tỷ lệ giá trị thực trả (prorated). Đơn VietQR đã thanh toán khi hủy hợp lệ cũng áp dụng đúng chuẩn hoàn tiền minh bạch kèm ảnh biên lai và xác nhận 2 chiều.")
        sb.appendLine()
        sb.appendLine("=== 4. HỆ THỐNG THƯƠNG HIỆU (${mergedBrands.size} HÃNG) & DANH MỤC (${categoryNames.size} NHÓM) ===")
        sb.appendLine("- Thương hiệu phân phối chính hãng: ${mergedBrands.joinToString(", ")}.")
        sb.appendLine("- Danh mục sản phẩm: ${categoryNames.joinToString(", ")}.")
        sb.appendLine()
        sb.appendLine("=== 5. MÃ GIẢM GIÁ (VOUCHER) ĐANG HOẠT ĐỘNG TRỰC TIẾP TRÊN HỆ THỐNG ===")
        if (activeVouchers.isEmpty()) {
            sb.appendLine("- Hiện tại không có mã giảm giá nào đang mở áp dụng.")
        } else {
            activeVouchers.forEach { v ->
                sb.appendLine("- Mã `${v.code}` (${v.name}): ${describeVoucherRule(v)}")
            }
        }
        sb.appendLine()
        sb.appendLine("=== 6. DANH MỤC SẢN PHẨM & TỒN KHO BIẾN THỂ THỰC TẾ (${activeCatalog.size} MẪU) ===")
        activeCatalog.forEachIndexed { index, item ->
            val p = item.product
            val effectivePrice = p.salePrice ?: p.basePrice
            sb.appendLine("${index + 1}. ID: \"${p.productId}\" | Tên: \"${p.name}\" | Hãng: ${p.brandId.uppercase()} | Danh mục: ${p.categoryId} | Trạng thái: ${p.status}")
            sb.appendLine("   - Giá bán: ${formatVnd(effectivePrice)} (Giá gốc: ${formatVnd(p.basePrice)})")
            sb.appendLine("   - Công năng: '${p.purpose}' | Đệm: '${p.cushioning ?: "Tiêu chuẩn"}' | Chất liệu: '${p.material ?: "Mesh"}' | Địa hình: '${p.terrain ?: "Đa năng"}'")
            sb.appendLine("   - Đánh giá: ${p.rating}/5 (${p.reviewCount} lượt) | Đã bán: ${p.totalSoldCount} đôi | Tổng tồn kho: ${p.totalStockQuantity}")
            if (item.variants.isNotEmpty()) {
                val variantSummary = item.variants.joinToString("; ") { v ->
                    val stockText = if (v.stock > 0 && v.status == "ACTIVE") "Còn ${v.stock} đôi" else "HẾT HÀNG"
                    "Màu ${v.color} - Size ${v.size}: ${formatVnd(v.price)} ($stockText)"
                }
                sb.appendLine("   - Biến thể: $variantSummary")
            }
        }
        sb.appendLine()
        sb.appendLine("=== 7. ĐỊNH DẠNG JSON ĐẦU RA BẮT BUỘC & VÍ DỤ MẪU (FEW-SHOT EXAMPLES) ===")
        sb.appendLine("Trả về DUY NHẤT 1 JSON object hợp lệ theo cấu trúc:")
        sb.appendLine("""{"reply": "...", "recommendations": [{"productId": "...", "reason": "<= 24 ký tự", "explanations": ["...", "...", "..."]}], "suggestedQuestions": ["...", "..."]}""")
        sb.appendLine()
        sb.appendLine("Ví dụ 1 (Câu hỏi danh mục rộng - trả về 3-4 mẫu đa dạng thế mạnh):")
        sb.appendLine("""
            Khách: "Các mẫu giày chạy bộ phù hợp?"
            JSON:
            {
              "reply": "Tại SoleSense hiện có các dòng giày chạy bộ chính hãng nổi bật, mình phân theo từng nhu cầu để bạn dễ chọn:\n• **Êm tối đa & Marathon**: **ASICS Gel-Nimbus 26** (3.690.000đ) – Đệm PureGEL + FF BLAST PLUS ECO siêu êm (còn size 40, 41, 42, 43).\n• **Chạy hàng ngày đa năng**: **Nike Pegasus 41** (3.200.000đ) – Đệm ReactX + Dual Air Zoom bật nảy (còn size 40, 41, 42).\n• **Giá tiết kiệm & Bán chạy**: **Giày Ultraboost 5** (2.450.000đ) – Đệm Light BOOST V2 êm ái (còn size 40, 41).\n• **Hỗ trợ bàn chân bẹt**: **ASICS Gel-Kayano 30** (3.890.000đ) – Khung ổn định 4D GUIDANCE SYSTEM chống sụp vòm (còn size 40, 41, 42).\nBạn thường chạy cự ly bao nhiêu km và mang size mấy để mình lọc chuẩn nhất nhé?",
              "recommendations": [
                {"productId": "asics_gel_nimbus_26_1011b794", "reason": "Siêu êm • 3.690.000đ", "explanations": ["Đệm PureGEL + FF BLAST PLUS ECO êm ái cho cự ly dài.", "Đánh giá 4.9/5 sao.", "Đang còn size 40, 41, 42, 43."]},
                {"productId": "nike_pegasus_41_fd2722_102", "reason": "Đa năng • 3.200.000đ", "explanations": ["Đệm ReactX + 2 túi Air Zoom hoàn trả lực tốt.", "Phù hợp chạy 5km - 21km hàng ngày.", "Còn sẵn size 40, 41, 42."]},
                {"productId": "adidas_ultraboost_5_white", "reason": "Giá tốt • 2.450.000đ", "explanations": ["Giảm sâu từ 4.900.000đ còn 2.450.000đ.", "Đệm Light BOOST V2 bảo vệ khớp gối.", "Còn sẵn size 40, 41."]},
                {"productId": "asics_gel_kayano_30_1011b548", "reason": "Hỗ trợ chân bẹt", "explanations": ["Công nghệ 4D GUIDANCE SYSTEM ổn định cổ chân.", "Giá ưu đãi 3.890.000đ.", "Còn sẵn size 40, 41, 42."]}
              ],
              "suggestedQuestions": ["So sánh Gel-Nimbus 26 và Pegasus 41", "Chân 25.5cm mang size mấy?", "Có mã giảm giá cho giày chạy bộ không?"]
            }
        """.trimIndent())
        sb.appendLine()
        sb.appendLine("Ví dụ 2 (Lọc đa tiêu chí kết hợp):")
        sb.appendLine("""
            Khách: "Tìm giày chạy bộ Nike dưới 3.5 triệu size 41"
            JSON:
            {
              "reply": "Khớp cả 4 tiêu chí (giày chạy bộ, hãng Nike, dưới 3.500.000đ và còn Size 41), mẫu phù hợp nhất cho bạn là **Nike Pegasus 41**:\n• **Giá ưu đãi**: **3.200.000đ** (tiết kiệm 300.000đ so với trần ngân sách, có thể áp thêm mã `RUNNING15` giảm 15%).\n• **Tồn kho Size 41**: Màu Trắng Bạc (còn 11 đôi) và Đen Trắng (còn 2 đôi).\n• **Công năng**: Đệm ReactX + Dual Air Zoom chuyên chạy đường nhựa 5km - 21km.",
              "recommendations": [
                {"productId": "nike_pegasus_41_fd2722_102", "reason": "Còn size 41 • 3,2tr", "explanations": ["Giá 3.200.000đ nằm gọn dưới mức 3.500.000đ.", "Đệm ReactX + Dual Air Zoom bật nảy tốt.", "Size 41 đang còn 11 đôi Trắng Bạc & 2 đôi Đen Trắng."]}
              ],
              "suggestedQuestions": ["Áp mã RUNNING15 cho đôi này còn bao nhiêu?", "So sánh với Adidas Supernova Rise"]
            }
        """.trimIndent())
        return sb.toString()
    }

    fun describeVoucherRule(v: Voucher): String {
        val benefit = when (v.discountType.uppercase(Locale.ROOT)) {
            "PERCENT" -> {
                val cap = if (v.maxDiscountAmount != null && v.maxDiscountAmount > 0) {
                    " (tối đa ${formatVnd(v.maxDiscountAmount)})"
                } else ""
                "Giảm ${v.discountValue.toInt()}%$cap"
            }
            "FREE_SHIPPING" -> "Miễn phí vận chuyển (giảm ${formatVnd(v.discountValue)})"
            else -> "Giảm trực tiếp ${formatVnd(v.discountValue)}"
        }
        val minOrder = if (v.minOrderValue > 0) " cho đơn từ ${formatVnd(v.minOrderValue)}" else " cho mọi đơn hàng"
        val scopeNote = when (v.scope.uppercase(Locale.ROOT)) {
            "CATEGORY" -> " [Áp dụng danh mục: ${v.applicableCategoryIds.joinToString(", ")}]"
            "BRAND" -> " [Áp dụng hãng: ${v.applicableBrandIds.joinToString(", ").uppercase()}]"
            "PRODUCT" -> " [Áp dụng một số sản phẩm chọn lọc]"
            else -> ""
        }
        val audienceNote = if (v.targetAudience == "NEW_CUSTOMER") " (Dành cho khách hàng mới)" else ""
        val remaining = (v.usageLimit - (v.usedCount + v.reservedCount)).coerceAtLeast(0)
        return "$benefit$minOrder$scopeNote$audienceNote – còn $remaining lượt."
    }

    // =========================================================================
    // 4. BỘ PARSE JSON THUẦN KOTLIN & HẬU KIỂM (POST-VALIDATION)
    // =========================================================================

    /**
     * Parse JSON có cấu trúc từ phản hồi Gemini (hỗ trợ cả markdown code fences ```json ... ```)
     * mà không phụ thuộc org.json của Android SDK.
     */
    fun parseStructuredAiOutput(
        rawOutput: String,
        validProducts: List<Product>,
        catalog: List<ProductWithVariants>
    ): CatalogAnalysisResult? {
        val cleaned = rawOutput.trim()
        val startIdx = cleaned.indexOf('{')
        val endIdx = cleaned.lastIndexOf('}')
        if (startIdx == -1 || endIdx <= startIdx) return null

        val jsonSlice = cleaned.substring(startIdx, endIdx + 1)
        val rootMap = SimpleJsonParser(jsonSlice).parseObjectOrNull() ?: return null
        val reply = (rootMap["reply"] as? String)?.trim().orEmpty()
        if (reply.isEmpty()) return null

        val activeValidProducts = validProducts.filter { it.status != "DISABLED" }
        val recommendedIds = mutableListOf<String>()
        val reasonsMap = mutableMapOf<String, String>()
        val explanationsMap = mutableMapOf<String, List<String>>()
        val questionsList = mutableListOf<String>()

        val recsRaw = rootMap["recommendations"] as? List<*> ?: emptyList<Any?>()
        for (entry in recsRaw) {
            val obj = entry as? Map<*, *> ?: continue
            val prodId = (obj["productId"] as? String)?.trim().orEmpty()
            val matchedProduct = activeValidProducts.find { it.productId == prodId } ?: continue
            if (matchedProduct.productId !in recommendedIds) {
                recommendedIds.add(matchedProduct.productId)
                val reason = (obj["reason"] as? String)?.trim()?.ifBlank { "Phù hợp nhu cầu" } ?: "Phù hợp nhu cầu"
                reasonsMap[matchedProduct.productId] = reason.take(26)

                val expRaw = obj["explanations"] as? List<*>
                val expLines = expRaw
                    ?.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } }
                    .orEmpty()
                explanationsMap[matchedProduct.productId] = if (expLines.isNotEmpty()) {
                    expLines
                } else {
                    buildDefaultExplanationsForProduct(matchedProduct, catalog)
                }
            }
        }

        val qRaw = rootMap["suggestedQuestions"] as? List<*> ?: emptyList<Any?>()
        for (q in qRaw) {
            val qStr = (q as? String)?.trim().orEmpty()
            if (qStr.isNotEmpty()) questionsList.add(qStr)
        }
        if (questionsList.isEmpty()) {
            questionsList.addAll(listOf("Kiểm tra size còn hàng?", "So sánh chi tiết các mẫu"))
        }

        return postValidateResult(
            CatalogAnalysisResult(
                reply = reply,
                recommendedProductIds = recommendedIds,
                recommendationReasons = reasonsMap,
                recommendationExplanations = explanationsMap,
                suggestedQuestions = questionsList
            ),
            validProducts
        )
    }

    /**
     * Hậu kiểm nghiêm ngặt:
     * - Loại bỏ mọi productId không tồn tại trong danh mục hoặc có trạng thái DISABLED (0 hallucination).
     * - Khử trùng lặp thứ tự giữ nguyên.
     * - Gắn nhãn cảnh báo "Tạm hết hàng" nếu sản phẩm có totalStockQuantity <= 0 hoặc OUT_OF_STOCK.
     */
    fun postValidateResult(
        result: CatalogAnalysisResult,
        allValidProducts: List<Product>
    ): CatalogAnalysisResult {
        val validById = allValidProducts
            .filter { it.status != "DISABLED" }
            .associateBy { it.productId }

        val cleanIds = result.recommendedProductIds
            .distinct()
            .filter { it in validById }

        val cleanReasons = LinkedHashMap<String, String>()
        val cleanExplanations = LinkedHashMap<String, List<String>>()

        for (id in cleanIds) {
            val prod = validById[id] ?: continue
            val isOut = prod.totalStockQuantity <= 0 || prod.status == "OUT_OF_STOCK"
            cleanReasons[id] = if (isOut) {
                "Tạm hết hàng"
            } else {
                result.recommendationReasons[id] ?: "Phù hợp nhu cầu"
            }
            val exps = result.recommendationExplanations[id]
            if (!exps.isNullOrEmpty()) {
                cleanExplanations[id] = exps
            }
        }

        return result.copy(
            recommendedProductIds = cleanIds,
            recommendationReasons = cleanReasons,
            recommendationExplanations = cleanExplanations,
            suggestedQuestions = result.suggestedQuestions.distinct().take(4)
        )
    }

    fun buildDefaultExplanationsForProduct(
        product: Product,
        catalog: List<ProductWithVariants>
    ): List<String> {
        val price = product.salePrice ?: product.basePrice
        val variants = catalog.find { it.product.productId == product.productId }?.variants.orEmpty()
        val activeSizes = variants
            .filter { it.stock > 0 && it.status == "ACTIVE" }
            .map { it.size }
            .distinct()
            .sorted()
        val sizeLine = if (activeSizes.isNotEmpty()) {
            "Đang còn sẵn các size: ${activeSizes.joinToString(", ")}."
        } else {
            "Hiện tạm hết size sẵn kho, vui lòng kiểm tra lịch về hàng."
        }
        val priceComparison = if (product.salePrice != null && product.salePrice < product.basePrice) {
            "Giá ưu đãi hiện tại: ${formatVnd(price)} (giảm từ ${formatVnd(product.basePrice)})."
        } else {
            "Giá niêm yết chính hãng: ${formatVnd(price)}."
        }
        return listOf(
            priceComparison,
            "Công nghệ đệm ${product.cushioning ?: "êm ái"}, phù hợp cho ${product.purpose.lowercase(Locale.getDefault())}.",
            sizeLine
        )
    }

    // =========================================================================
    // 5. BỘ PHÂN TÍCH THÔNG MINH ĐA TIÊU CHÍ (SMART CATALOG ANALYZER)
    // =========================================================================

    fun analyze(
        userMessage: Message,
        catalog: List<ProductWithVariants>,
        vouchers: List<Voucher> = emptyList(),
        brands: List<Brand> = emptyList(),
        categories: List<Category> = emptyList(),
        recentMessages: List<Message> = emptyList(),
        verifiedProductContextNote: String = ""
    ): CatalogAnalysisResult {
        val rawQuery = userMessage.content.trim()
        val qLower = rawQuery.lowercase(Locale.getDefault())
        val qAscii = normalizeAscii(rawQuery)
        val allProducts = catalog.map { it.product }
        val activeCatalog = catalog.filter { it.product.status != "DISABLED" }
        val inStockCatalog = activeCatalog.filter { it.product.status == "ACTIVE" && it.product.totalStockQuantity > 0 }

        // 1. Kết thúc hội thoại -> Gắn cờ đánh giá sao
        if (isEndingConversation(qAscii)) {
            return CatalogAnalysisResult(
                reply = "Cảm ơn bạn đã trò chuyện cùng **SoleSense AI**! Chúc bạn một ngày thật nhiều niềm vui và chọn được đôi giày ưng ý nhất. 👟✨\n\nBạn có hài lòng với phần tư vấn vừa rồi của mình không? Hãy bấm chọn số sao bên dưới để đánh giá trải nghiệm nhé!",
                suggestedQuestions = listOf(
                    "Bắt đầu cuộc trò chuyện mới",
                    "Xem giày chạy bộ bán chạy",
                    "Kiểm tra mã giảm giá"
                ),
                eventCode = "AI_ENDED_RATING"
            )
        }

        // 2. Chặn hỏi thông tin nhạy cảm / bảo mật
        if (qAscii.contains("mat khau") || qAscii.contains("ma otp") || qAscii.contains("so the ngan hang") || qAscii.contains("cvv")) {
            return CatalogAnalysisResult(
                reply = "Vì lý do an toàn bảo mật tài khoản, **SoleSense AI** tuyệt đối không bao giờ yêu cầu hay tiếp nhận mật khẩu, mã OTP hoặc thông tin thẻ thanh toán của bạn. Nếu cần hỗ trợ tài khoản, bạn có thể nhấn nút **Gặp nhân viên** để bộ phận CSKH chính thức hỗ trợ nhé!",
                suggestedQuestions = listOf(
                    "Chính sách thanh toán VietQR",
                    "Tư vấn giày chạy bộ phù hợp",
                    "Gặp nhân viên hỗ trợ"
                )
            )
        }

        // 3. Phân tích tín hiệu & facet từ câu hỏi
        val mentionedAll = findMentionedProducts(rawQuery, activeCatalog)
        val isComparison = detectComparisonIntent(qAscii)
        val footAdvice = extractFootSizeAdvice(qAscii)
        val explicitSize = extractExplicitEuSize(qAscii)
        val targetSize = explicitSize ?: footAdvice?.recommendedEuSize
        val budget = extractBudgetConstraint(rawQuery)
        val matchedBrands = extractBrands(qAscii)
        val matchedCategory = extractCategory(qAscii)
        val features = extractFeatureTags(qAscii)
        val colorTarget = extractColorTarget(qAscii)
        val sortIntent = extractSortIntent(qAscii)
        val policyTopics = extractPolicyTopics(qAscii)
        val isVoucherQuery = detectVoucherIntent(qAscii, vouchers)
        val isStoreOverview = detectStoreOverviewIntent(qAscii)

        // 4. Xử lý trường hợp khách gửi câu hỏi đính kèm sản phẩm từ màn hình Chi tiết sản phẩm (Pinned Product)
        if (!userMessage.productId.isNullOrBlank()) {
            // Nếu khách đính kèm 1 đôi và hỏi "So sánh với ..." -> Chuyển sang luồng So sánh động
            val pinnedItem = catalog.find { it.product.productId == userMessage.productId }
            if (isComparison && pinnedItem != null && pinnedItem.product.status != "DISABLED") {
                val others = mentionedAll.filter { it.product.productId != pinnedItem.product.productId }
                val compareTargets = if (others.isNotEmpty()) {
                    listOf(pinnedItem) + others.take(2)
                } else {
                    val peer = inStockCatalog
                        .filter { it.product.productId != pinnedItem.product.productId && it.product.categoryId == pinnedItem.product.categoryId }
                        .maxByOrNull { it.product.rating }
                        ?: inStockCatalog.firstOrNull { it.product.productId != pinnedItem.product.productId }
                    listOfNotNull(pinnedItem, peer)
                }
                if (compareTargets.size >= 2) {
                    return postValidateResult(buildDynamicComparisonResult(compareTargets, activeCatalog), allProducts)
                }
            }
            return postValidateResult(
                handlePinnedProductContext(
                    userMessage = userMessage,
                    pinnedItem = pinnedItem,
                    activeCatalog = activeCatalog,
                    inStockCatalog = inStockCatalog,
                    vouchers = vouchers,
                    footAdvice = footAdvice,
                    explicitSize = explicitSize
                ),
                allProducts
            )
        }

        if (activeCatalog.isEmpty()) {
            return CatalogAnalysisResult(
                reply = "Hiện tại hệ thống đang cập nhật lại danh mục kho hàng SoleSense. Bạn vui lòng thử lại sau ít phút nhé!",
                suggestedQuestions = listOf("Kiểm tra mã giảm giá", "Chính sách đổi trả 7 ngày")
            )
        }

        val hasSubstantiveQueryFacet = mentionedAll.isNotEmpty() ||
            isComparison ||
            footAdvice != null ||
            explicitSize != null ||
            budget != null ||
            matchedBrands.isNotEmpty() ||
            matchedCategory != null ||
            features.isNotEmpty() ||
            colorTarget != null ||
            sortIntent != null ||
            policyTopics.isNotEmpty() ||
            isVoucherQuery ||
            isStoreOverview

        // 5. Chào hỏi / bắt đầu lại / cảm ơn đơn thuần
        if (!hasSubstantiveQueryFacet) {
            if (qAscii.contains("bat dau cuoc tro chuyen moi") || qAscii.contains("tro chuyen moi") || qAscii.contains("bat dau lai")) {
                return CatalogAnalysisResult(
                    reply = "Chào mừng bạn quay lại! 👋 Mình là **SoleSense AI**, sẵn sàng tư vấn chọn giày từ **7 thương hiệu chính hãng** (Nike, Adidas, ASICS, New Balance, Converse, Puma, Reebok). Hôm nay bạn muốn tìm giày **chạy bộ, đi chơi, bóng rổ** hay kiểm tra **size theo chiều dài chân**?",
                    suggestedQuestions = listOf(
                        "Các mẫu giày chạy bộ phù hợp",
                        "Shop hiện có bao nhiêu sản phẩm?",
                        "Chân dài 25.5cm mang size mấy?",
                        "Xem mã giảm giá đang có"
                    )
                )
            }
            if (isPureThanks(qAscii)) {
                return CatalogAnalysisResult(
                    reply = "Không có gì đâu ạ! Rất vui vì đã hỗ trợ được bạn. 😊 Nếu cần kiểm tra thêm size giày, so sánh mẫu hoặc xem mã giảm giá thì cứ nhắn mình nhé, hoặc gõ **\"Kết thúc cuộc trò chuyện\"** để đánh giá trải nghiệm nha!",
                    suggestedQuestions = listOf(
                        "Kết thúc cuộc trò chuyện",
                        "Xem mã giảm giá hiện có",
                        "Các mẫu giày chạy bộ phù hợp"
                    )
                )
            }
            if (isPureGreeting(qAscii)) {
                return CatalogAnalysisResult(
                    reply = "Xin chào bạn! 👋 Mình là **SoleSense AI** – chuyên gia tư vấn giày thể thao chính hãng tại SoleSense. Bạn đang tìm giày để **chạy bộ, đi học/đi chơi, chơi bóng rổ hay tập gym**, hoặc cần **đo chân chọn size EU chuẩn** để mình gợi ý ngay nhé?",
                    suggestedQuestions = listOf(
                        "Các mẫu giày chạy bộ phù hợp",
                        "Tư vấn giày đi học đi chơi dưới 3 triệu",
                        "Chân dài 24.5cm đi size mấy?",
                        "Shop có mã giảm giá nào?"
                    )
                )
            }
        }

        // 6. Khôi phục sản phẩm ngữ cảnh từ lịch sử hội thoại (Multi-turn follow-up)
        val historyItems = resolveHistoryContextProducts(qAscii, recentMessages, activeCatalog)

        // 7. LUỒNG SO SÁNH ĐỘNG (DYNAMIC COMPARISON - BẤT KỲ 2-3 SẢN PHẨM NÀO)
        if (isComparison) {
            val targets = resolveComparisonTargets(
                mentionedItems = mentionedAll,
                historyItems = historyItems,
                inStockCatalog = inStockCatalog,
                category = matchedCategory,
                brands = matchedBrands
            )
            if (targets.size >= 2) {
                return postValidateResult(buildDynamicComparisonResult(targets, activeCatalog), allProducts)
            }
        }

        // 8. LUỒNG TỔNG QUAN KHO HÀNG & 7 THƯƠNG HIỆU
        if (isStoreOverview && mentionedAll.isEmpty() && budget == null && targetSize == null && matchedCategory == null) {
            return postValidateResult(
                buildStoreOverviewResult(activeCatalog, inStockCatalog, brands, categories),
                allProducts
            )
        }

        // 9. LUỒNG CHÍNH SÁCH CỬA HÀNG & MÃ GIẢM GIÁ VOUCHER TRỰC TIẾP
        val isPrimaryVoucherOrPolicyQuery = (isVoucherQuery || policyTopics.isNotEmpty()) &&
            mentionedAll.isEmpty() &&
            budget == null &&
            footAdvice == null &&
            explicitSize == null &&
            sortIntent == null &&
            (matchedBrands.isEmpty() || isVoucherQuery)

        if (isPrimaryVoucherOrPolicyQuery) {
            return postValidateResult(
                buildVoucherAndPolicyResult(
                    rawQuery = rawQuery,
                    qAscii = qAscii,
                    vouchers = vouchers,
                    policyTopics = policyTopics,
                    isVoucherQuery = isVoucherQuery,
                    matchedCategory = matchedCategory
                ),
                allProducts
            )
        }

        // 10. LUỒNG HỘI THOẠI NHIỀU LƯỢT HỎI TIẾP VỀ MẪU TRƯỚC ("Đôi đầu tiên còn size 41 không?", "Còn màu nào khác?")
        if (mentionedAll.isEmpty() && historyItems.isNotEmpty() && isReferencingPreviousTurn(qAscii)) {
            return postValidateResult(
                buildHistoryFollowUpResult(
                    qAscii = qAscii,
                    targetItems = historyItems,
                    targetSize = targetSize,
                    footAdvice = footAdvice,
                    colorTarget = colorTarget,
                    sortIntent = sortIntent,
                    vouchers = vouchers,
                    activeCatalog = activeCatalog,
                    inStockCatalog = inStockCatalog
                ),
                allProducts
            )
        }

        // 11. LUỒNG HỎI ĐÍCH DANH 1 MẪU GIÀY CỤ THỂ
        if (mentionedAll.size == 1 && matchedCategory == null && budget == null && sortIntent == null) {
            return postValidateResult(
                buildSingleProductDetailResult(
                    item = mentionedAll.first(),
                    targetSize = targetSize,
                    footAdvice = footAdvice,
                    colorTarget = colorTarget,
                    vouchers = vouchers,
                    activeCatalog = activeCatalog,
                    inStockCatalog = inStockCatalog
                ),
                allProducts
            )
        }

        // 12. KIỂM TRA CÂU HỎI NGOÀI LỀ (OFF-TOPIC REDIRECT)
        if (!hasSubstantiveQueryFacet && !containsAnyShoeOrStoreKeyword(qAscii)) {
            return CatalogAnalysisResult(
                reply = "Chủ đề bạn nhắc tới thú vị thật đấy! 😄 Tuy nhiên mình là **SoleSense AI** – trợ lý chuyên sâu về giày thể thao chính hãng, chọn size chân và chính sách mua sắm tại **SoleSense** nên xin phép chỉ tư vấn trong lĩnh vực này thôi nhé. Bạn có muốn mình gợi ý các mẫu giày chạy bộ êm ái hay sneaker phối đồ đang bán chạy nhất không?",
                recommendedProductIds = emptyList(),
                suggestedQuestions = listOf(
                    "Các mẫu giày chạy bộ phù hợp",
                    "Tư vấn sneaker đi chơi dưới 3 triệu",
                    "Chân dài 25.5cm đi size mấy?",
                    "Kiểm tra mã giảm giá SoleSense"
                )
            )
        }

        // 13. LUỒNG LỌC ĐA TIÊU CHÍ + CHẤM ĐIỂM ĐỘ PHÙ HỢP + NỚI LỎNG CÓ THỨ TỰ
        return postValidateResult(
            buildMultiFacetRecommendationResult(
                qAscii = qAscii,
                activeCatalog = activeCatalog,
                inStockCatalog = inStockCatalog,
                mentionedItems = mentionedAll,
                matchedCategory = matchedCategory,
                matchedBrands = matchedBrands,
                budget = budget,
                targetSize = targetSize,
                footAdvice = footAdvice,
                features = features,
                colorTarget = colorTarget,
                sortIntent = sortIntent,
                vouchers = vouchers
            ),
            allProducts
        )
    }

    // =========================================================================
    // 6. CÁC BỘ XỬ LÝ CHI TIẾT TỪNG LUỒNG NGHIỆP VỤ
    // =========================================================================

    private fun handlePinnedProductContext(
        userMessage: Message,
        pinnedItem: ProductWithVariants?,
        activeCatalog: List<ProductWithVariants>,
        inStockCatalog: List<ProductWithVariants>,
        vouchers: List<Voucher>,
        footAdvice: FootSizeAdvice?,
        explicitSize: String?
    ): CatalogAnalysisResult {
        // Sản phẩm không tồn tại hoặc đã bị Admin ẩn (DISABLED)
        if (pinnedItem == null || pinnedItem.product.status == "DISABLED") {
            val alt = inStockCatalog.firstOrNull()
            if (alt == null) {
                return CatalogAnalysisResult(
                    reply = "Rất tiếc, sản phẩm **${userMessage.productName ?: "bạn đang xem"}** hiện đã **ngừng kinh doanh** tại SoleSense.",
                    suggestedQuestions = listOf("Xem mã giảm giá", "Gặp nhân viên hỗ trợ")
                )
            }
            val altPrice = alt.product.salePrice ?: alt.product.basePrice
            return CatalogAnalysisResult(
                reply = "Lưu ý: Sản phẩm **${userMessage.productName ?: "bạn vừa chọn"}** hiện đã **ngừng kinh doanh** trên hệ thống SoleSense.\n\nMình gợi ý bạn tham khảo mẫu thay thế đang rất được ưa chuộng là **${alt.product.name}** (**${formatVnd(altPrice)}**) – trang bị đệm ${alt.product.cushioning ?: "cao cấp"}, phù hợp cho ${alt.product.purpose.lowercase(Locale.getDefault())} nhé!",
                recommendedProductIds = listOf(alt.product.productId),
                recommendationReasons = mapOf(alt.product.productId to "Mẫu thay thế nổi bật"),
                recommendationExplanations = mapOf(
                    alt.product.productId to buildDefaultExplanationsForProduct(alt.product, activeCatalog)
                ),
                suggestedQuestions = listOf(
                    "${alt.product.name} còn size nào?",
                    "Các mẫu giày chạy bộ phù hợp",
                    "Kiểm tra mã giảm giá"
                )
            )
        }

        val prod = pinnedItem.product
        val effectivePrice = prod.salePrice ?: prod.basePrice

        // Sản phẩm đang tạm hết sạch tồn kho (OUT_OF_STOCK)
        if (prod.status == "OUT_OF_STOCK" || prod.totalStockQuantity <= 0) {
            val peer = inStockCatalog.firstOrNull {
                it.product.productId != prod.productId && it.product.categoryId == prod.categoryId
            } ?: inStockCatalog.firstOrNull { it.product.productId != prod.productId }

            val recIds = mutableListOf(prod.productId)
            val reasons = mutableMapOf(prod.productId to "Tạm hết hàng")
            val explanations = mutableMapOf(
                prod.productId to buildDefaultExplanationsForProduct(prod, activeCatalog)
            )
            var peerLine = ""
            if (peer != null) {
                val peerPrice = peer.product.salePrice ?: peer.product.basePrice
                recIds.add(peer.product.productId)
                reasons[peer.product.productId] = "Sẵn kho • ${formatVnd(peerPrice)}"
                explanations[peer.product.productId] = buildDefaultExplanationsForProduct(peer.product, activeCatalog)
                peerLine = "\n• **Gợi ý sẵn hàng tương đương**: Bạn có thể tham khảo ngay **${peer.product.name}** (**${formatVnd(peerPrice)}**) cùng phân khúc đang có sẵn size giao ngay."
            }

            return CatalogAnalysisResult(
                reply = "Về mẫu **${prod.name}** bạn đang xem:\n• Hiện tại tất cả các size của mẫu này đang **tạm hết hàng** trên hệ thống.$peerLine",
                recommendedProductIds = recIds,
                recommendationReasons = reasons,
                recommendationExplanations = explanations,
                suggestedQuestions = listOf(
                    peer?.let { "${it.product.name} còn size 41 không?" } ?: "Xem các mẫu còn hàng",
                    "Nhờ nhân viên báo khi về hàng"
                )
            )
        }

        val requestedColor = userMessage.productColor?.takeIf { it.isNotBlank() }
        val requestedSize = explicitSize ?: footAdvice?.recommendedEuSize ?: userMessage.productSize?.takeIf { it.isNotBlank() }

        val matchedVariant = pinnedItem.variants.find { v ->
            val colorOk = requestedColor == null || v.color.equals(requestedColor, ignoreCase = true)
            val sizeOk = requestedSize == null || v.size.equals(requestedSize, ignoreCase = true)
            colorOk && sizeOk
        }

        val recIds = mutableListOf(prod.productId)
        val reasons = mutableMapOf<String, String>()
        val explanations = mutableMapOf<String, List<String>>()

        val stockLine = when {
            matchedVariant != null && matchedVariant.stock > 0 && matchedVariant.status == "ACTIVE" -> {
                reasons[prod.productId] = "Còn size ${matchedVariant.size} (${matchedVariant.stock} đôi)"
                "Phiên bản **Màu ${matchedVariant.color} • Size ${matchedVariant.size}** hiện **CÒN HÀNG (${matchedVariant.stock} đôi)** với giá chuẩn **${formatVnd(matchedVariant.price)}**."
            }
            requestedSize != null -> {
                val sameSizeOtherColors = pinnedItem.variants.filter {
                    it.size.equals(requestedSize, ignoreCase = true) && it.stock > 0 && it.status == "ACTIVE"
                }
                if (sameSizeOtherColors.isNotEmpty()) {
                    reasons[prod.productId] = "Size $requestedSize còn màu khác"
                    "Màu ${requestedColor ?: "bạn chọn"} ở Size $requestedSize hiện đã hết, nhưng **Size $requestedSize** vẫn còn sẵn ở: " +
                        sameSizeOtherColors.joinToString(", ") { "**Màu ${it.color}** (còn ${it.stock} đôi)" } + "."
                } else {
                    reasons[prod.productId] = "Size $requestedSize tạm hết"
                    val otherAvailable = pinnedItem.variants.filter { it.stock > 0 && it.status == "ACTIVE" }
                    val altSizes = if (otherAvailable.isNotEmpty()) {
                        "Các biến thể đang còn hàng của mẫu này gồm: " +
                            otherAvailable.joinToString(", ") { "**${it.color} - Size ${it.size}** (còn ${it.stock} đôi)" } + "."
                    } else {
                        "Hiện các biến thể khác cũng đang tạm hết hàng."
                    }
                    // Gợi ý thêm 1 mẫu cùng danh mục còn đúng size khách cần
                    val sameCatWithSize = inStockCatalog.firstOrNull { cand ->
                        cand.product.productId != prod.productId &&
                            cand.product.categoryId == prod.categoryId &&
                            cand.variants.any { v -> v.size == requestedSize && v.stock > 0 && v.status == "ACTIVE" }
                    }
                    val peerSuggestion = if (sameCatWithSize != null) {
                        val sp = sameCatWithSize.product
                        val spPrice = sp.salePrice ?: sp.basePrice
                        recIds.add(sp.productId)
                        reasons[sp.productId] = "Còn size $requestedSize • ${formatVnd(spPrice)}"
                        explanations[sp.productId] = buildDefaultExplanationsForProduct(sp, activeCatalog)
                        "\n• Nếu bạn cần đúng **Size $requestedSize**, mẫu cùng dòng **${sp.name}** (${formatVnd(spPrice)}) hiện đang còn sẵn hàng!"
                    } else ""
                    "Lưu ý: Phiên bản **${requestedColor?.let { "Màu $it • " } ?: ""}Size $requestedSize** hiện **ĐÃ HẾT HÀNG**. $altSizes$peerSuggestion"
                }
            }
            else -> {
                val activeSizes = pinnedItem.variants.filter { it.stock > 0 && it.status == "ACTIVE" }
                    .joinToString(", ") { "${it.color} size ${it.size} (${it.stock})" }
                reasons[prod.productId] = "Giá ${formatVnd(effectivePrice)}"
                "Mẫu này đang có giá ưu đãi **${formatVnd(effectivePrice)}** (gốc ${formatVnd(prod.basePrice)}), sẵn kho: $activeSizes."
            }
        }

        explanations[prod.productId] = buildDefaultExplanationsForProduct(prod, activeCatalog)

        val bestVoucher = findBestApplicableVoucher(vouchers, prod, effectivePrice)
        val voucherNote = if (bestVoucher != null) {
            val discount = bestVoucher.calculateDiscountAmount(effectivePrice)
            "\n• **Ưu đãi áp mã**: Bạn có thể dùng mã `${bestVoucher.code}` để giảm thêm **${formatVnd(discount)}** (chỉ còn **${formatVnd((effectivePrice - discount).coerceAtLeast(0.0))}**)."
        } else ""

        val footNote = if (footAdvice != null) "\n• **Tư vấn size chân**: ${footAdvice.guidanceText}" else ""

        return CatalogAnalysisResult(
            reply = "Thông tin kiểm tra trực tiếp từ kho cho mẫu **${prod.name}**:\n• $stockLine\n• **Công nghệ & Công năng**: Đệm ${prod.cushioning ?: "êm ái"}, chất liệu ${prod.material ?: "thoáng khí"}, tối ưu cho ${prod.purpose.lowercase(Locale.getDefault())}.$footNote$voucherNote",
            recommendedProductIds = recIds,
            recommendationReasons = reasons,
            recommendationExplanations = explanations,
            suggestedQuestions = listOf(
                "Form đôi ${prod.name} có cần tăng size không?",
                "So sánh ${prod.name} với mẫu cùng tầm giá",
                "Chính sách đổi size trong 7 ngày"
            )
        )
    }

    private fun resolveComparisonTargets(
        mentionedItems: List<ProductWithVariants>,
        historyItems: List<ProductWithVariants>,
        inStockCatalog: List<ProductWithVariants>,
        category: String?,
        brands: List<String>
    ): List<ProductWithVariants> {
        if (mentionedItems.size >= 2) {
            return mentionedItems.take(3)
        }
        if (mentionedItems.size == 1) {
            val first = mentionedItems.first()
            val secondFromHistory = historyItems.firstOrNull { it.product.productId != first.product.productId }
            val second = secondFromHistory ?: inStockCatalog
                .filter { it.product.productId != first.product.productId && it.product.categoryId == first.product.categoryId }
                .maxByOrNull { it.product.totalSoldCount }
                ?: inStockCatalog.firstOrNull { it.product.productId != first.product.productId }
            return listOfNotNull(first, second)
        }
        if (historyItems.size >= 2) {
            return historyItems.take(2)
        }
        val pool = inStockCatalog.filter { item ->
            (category == null || item.product.categoryId.equals(category, ignoreCase = true)) &&
                (brands.isEmpty() || item.product.brandId.lowercase(Locale.ROOT) in brands)
        }.ifEmpty { inStockCatalog }
        return pool.sortedByDescending { it.product.totalSoldCount }.take(2)
    }

    private fun buildDynamicComparisonResult(
        targets: List<ProductWithVariants>,
        activeCatalog: List<ProductWithVariants>
    ): CatalogAnalysisResult {
        val compared = targets.take(3)
        val sb = StringBuilder()
        val namesJoined = compared.joinToString(" và ") { "**${it.product.name}**" }
        sb.appendLine("Dưới đây là bảng so sánh chi tiết giữa $namesJoined dựa trên dữ liệu thực tế tại SoleSense:")
        sb.appendLine()

        val recIds = mutableListOf<String>()
        val reasons = LinkedHashMap<String, String>()
        val explanations = LinkedHashMap<String, List<String>>()

        val minPrice = compared.minOf { it.product.salePrice ?: it.product.basePrice }
        val maxRating = compared.maxOf { it.product.rating }

        compared.forEachIndexed { idx, item ->
            val p = item.product
            val price = p.salePrice ?: p.basePrice
            val inStockSizes = item.variants
                .filter { it.stock > 0 && it.status == "ACTIVE" }
                .map { it.size }
                .distinct()
                .sorted()
            val sizeText = if (inStockSizes.isNotEmpty()) "Size ${inStockSizes.joinToString(", ")}" else "Tạm hết hàng"

            recIds.add(p.productId)
            val badge = when {
                compared.size > 1 && price == minPrice -> "Tiết kiệm • ${formatVnd(price)}"
                p.rating == maxRating -> "Đánh giá ${p.rating}★ • ${formatVnd(price)}"
                else -> "${p.brandId.uppercase()} • ${formatVnd(price)}"
            }
            reasons[p.productId] = badge.take(26)
            explanations[p.productId] = buildDefaultExplanationsForProduct(p, activeCatalog)

            sb.appendLine("${idx + 1}. **${p.name}** – Giá: **${formatVnd(price)}** (Hãng: ${OFFICIAL_BRAND_DISPLAY[p.brandId.lowercase()] ?: p.brandId.uppercase()})")
            sb.appendLine("   • **Công nghệ đệm & Chất liệu**: ${p.cushioning ?: "Đệm tiêu chuẩn"} | ${p.material ?: "Thoáng khí"}.")
            sb.appendLine("   • **Thế mạnh sử dụng**: ${p.purpose}.")
            sb.appendLine("   • **Đánh giá & Doanh số**: ${p.rating}/5★ (${p.reviewCount} đánh giá, đã bán ${p.totalSoldCount} đôi).")
            sb.appendLine("   • **Tồn kho sẵn giao**: $sizeText.")
            sb.appendLine()
        }

        if (compared.size >= 2) {
            val first = compared[0].product
            val second = compared[1].product
            val p1 = first.salePrice ?: first.basePrice
            val p2 = second.salePrice ?: second.basePrice
            val diff = abs(p1 - p2)
            val cheaper = if (p1 <= p2) first else second
            val pricier = if (p1 <= p2) second else first
            val diffNote = if (diff > 0) {
                "**${cheaper.name}** giúp tiết kiệm ngân sách hơn **${formatVnd(diff)}** (${cheaper.purpose.lowercase(Locale.getDefault())}); trong khi **${pricier.name}** nổi bật với ${pricier.cushioning ?: "công nghệ cao cấp"} chuyên cho **${pricier.purpose.lowercase(Locale.getDefault())}**."
            } else {
                "Hai mẫu có cùng mức giá **${formatVnd(p1)}**: chọn **${first.name}** nếu bạn ưu tiên **${first.purpose.lowercase(Locale.getDefault())}**, hoặc chọn **${second.name}** nếu bạn cần **${second.purpose.lowercase(Locale.getDefault())}**."
            }
            sb.append("👉 **Lời khuyên chọn nhanh**: $diffNote")
        }

        return CatalogAnalysisResult(
            reply = sb.toString().trim(),
            recommendedProductIds = recIds,
            recommendationReasons = reasons,
            recommendationExplanations = explanations,
            suggestedQuestions = listOf(
                "${compared.first().product.name} còn size 41 không?",
                "Chân 25.5cm nên đi size mấy?",
                "Áp mã giảm giá nào lợi nhất cho 2 đôi này?"
            )
        )
    }

    private fun buildStoreOverviewResult(
        activeCatalog: List<ProductWithVariants>,
        inStockCatalog: List<ProductWithVariants>,
        brands: List<Brand>,
        categories: List<Category>
    ): CatalogAnalysisResult {
        val totalModels = activeCatalog.size
        val totalStockPairs = activeCatalog.sumOf { it.product.totalStockQuantity }
        val minPrice = activeCatalog.minOfOrNull { it.product.salePrice ?: it.product.basePrice } ?: 0.0
        val maxPrice = activeCatalog.maxOfOrNull { it.product.salePrice ?: it.product.basePrice } ?: 0.0

        val allBrandIds = LinkedHashSet<String>()
        OFFICIAL_BRAND_DISPLAY.keys.forEach { allBrandIds.add(it) }
        brands.filter { it.status.equals("ACTIVE", ignoreCase = true) }.forEach { allBrandIds.add(it.brandId.lowercase()) }
        activeCatalog.forEach { allBrandIds.add(it.product.brandId.lowercase()) }

        val byBrand = activeCatalog.groupBy { it.product.brandId.lowercase() }
        val brandLines = allBrandIds.joinToString("\n") { bId ->
            val displayName = brands.find { it.brandId.equals(bId, ignoreCase = true) }?.name
                ?: OFFICIAL_BRAND_DISPLAY[bId]
                ?: bId.uppercase()
            val items = byBrand[bId].orEmpty()
            if (items.isNotEmpty()) {
                "• **$displayName** (${items.size} mẫu): ${items.joinToString(", ") { it.product.name }}"
            } else {
                "• **$displayName**: Thương hiệu chính hãng trên hệ thống (đang chờ cập nhật đợt hàng mới)"
            }
        }

        val featured = selectDiverseShowcase(inStockCatalog.ifEmpty { activeCatalog }, maxCount = 4)
        val recIds = featured.map { it.product.productId }
        val reasons = featured.associate { item ->
            val price = item.product.salePrice ?: item.product.basePrice
            item.product.productId to "${(OFFICIAL_BRAND_DISPLAY[item.product.brandId.lowercase()] ?: item.product.brandId.uppercase())} • ${formatVnd(price)}".take(26)
        }
        val explanations = featured.associate { item ->
            item.product.productId to buildDefaultExplanationsForProduct(item.product, activeCatalog)
        }

        val catCount = if (categories.isNotEmpty()) categories.size else OFFICIAL_CATEGORY_DISPLAY.size

        val reply = "Hiện tại hệ thống **SoleSense** phân phối chính hãng **${allBrandIds.size} thương hiệu lớn** thuộc **$catCount danh mục** (Chạy bộ, Thời trang, Bóng rổ, Tập luyện), với **$totalModels mẫu giày đang mở bán** (tổng tồn kho **$totalStockPairs đôi** sẵn sàng giao ngay):\n\n" +
            "$brandLines\n\n" +
            "💰 **Khoảng giá niêm yết**: Từ **${formatVnd(minPrice)}** đến **${formatVnd(maxPrice)}**.\n" +
            "Bạn muốn mình tư vấn chi tiết theo hãng nào hay theo nhu cầu sử dụng?"

        return CatalogAnalysisResult(
            reply = reply,
            recommendedProductIds = recIds,
            recommendationReasons = reasons,
            recommendationExplanations = explanations,
            suggestedQuestions = listOf(
                "Các mẫu giày chạy bộ phù hợp",
                "Sản phẩm nào đang có giá rẻ nhất?",
                "Xem mã giảm giá đang hoạt động",
                "Chân dài 25.5cm đi size mấy?"
            )
        )
    }

    private fun buildVoucherAndPolicyResult(
        rawQuery: String,
        qAscii: String,
        vouchers: List<Voucher>,
        policyTopics: Set<PolicyTopic>,
        isVoucherQuery: Boolean,
        matchedCategory: String?
    ): CatalogAnalysisResult {
        val sections = mutableListOf<String>()
        val activeVouchers = vouchers.filter { it.isCurrentlyActive() }

        // Nếu khách hỏi đích danh 1 mã voucher cụ thể (kể cả mã hết hạn / hết lượt / chưa diễn ra)
        val mentionedSpecificVoucher = vouchers.firstOrNull { v ->
            v.code.isNotBlank() && Regex("""(?<![a-z0-9])${Regex.escape(v.code.lowercase(Locale.ROOT))}(?![a-z0-9])""").containsMatchIn(qAscii)
        }

        if (mentionedSpecificVoucher != null && !mentionedSpecificVoucher.isCurrentlyActive()) {
            val statusReason = when (mentionedSpecificVoucher.calculateStatus()) {
                "EXPIRED" -> "đã **quá hạn sử dụng**"
                "EXHAUSTED" -> "đã **hết sạch lượt sử dụng** (${mentionedSpecificVoucher.usedCount}/${mentionedSpecificVoucher.usageLimit} lượt)"
                "SCHEDULED" -> "hiện **chưa đến thời gian mở áp dụng**"
                "DISABLED" -> "hiện đang **tạm ngưng áp dụng**"
                else -> "không khả dụng lúc này"
            }
            sections.add("⚠️ **Kiểm tra mã `${mentionedSpecificVoucher.code}`**: Mã này $statusReason nên không thể áp dụng cho đơn hàng hiện tại.")
        }

        if (isVoucherQuery || mentionedSpecificVoucher != null) {
            if (activeVouchers.isNotEmpty()) {
                val sortedVouchers = if (matchedCategory != null) {
                    activeVouchers.sortedByDescending { v ->
                        if (v.scope == "CATEGORY" && v.applicableCategoryIds.any { it.equals(matchedCategory, true) }) 1 else 0
                    }
                } else {
                    activeVouchers
                }
                val voucherLines = sortedVouchers.joinToString("\n") { v ->
                    "• **Mã `${v.code}`**: ${describeVoucherRule(v)}"
                }
                sections.add("🎁 **Các mã giảm giá (Voucher) đang hoạt động tại SoleSense**:\n$voucherLines")
            } else {
                sections.add("🎁 **Mã giảm giá**: Hiện tại hệ thống đang cập nhật chương trình khuyến mãi mới, bạn có thể kiểm tra lại tại mục Voucher ở bước Thanh toán nhé.")
            }
        }

        if (PolicyTopic.EXCHANGE_RETURN in policyTopics) {
            sections.add(
                "🔄 **Chính sách Đổi hàng & Trả hàng hoàn tiền (trong 7 ngày)**:\n" +
                    "• **Đổi hàng (miễn phí đổi size / màu đồng giá lần đầu)**: Áp dụng cho các biến thể còn hàng đồng giá trong cùng mẫu giày (khi gửi yêu cầu cần chụp **2 – 5 ảnh**, bắt buộc có ảnh thân giày và **mặt dưới đế giày** chưa mòn). Ngay khi cửa hàng duyệt, hệ thống tự động **giữ chỗ đôi mới trong 7 ngày** chờ thu hồi đôi cũ về kho kiểm định. Nếu muốn đổi sang mẫu giày khác, bạn chỉ cần chọn Trả hàng hoàn tiền rồi đặt đơn mới.\n" +
                    "• **Trả hàng & hoàn tiền**: Áp dụng khi lỗi nhà sản xuất, giao sai mẫu, hư hỏng vận chuyển, khác mô tả hoặc hết size thay thế. Bạn **không cần nhập STK lúc gửi yêu cầu**; ngay sau khi cửa hàng duyệt, bạn nhập số tài khoản ngân hàng ngay trên đơn hàng.\n" +
                    "• **Hoàn tiền minh bạch 2 chiều (cả trả hàng & hủy đơn VietQR đã thanh toán)**: Sau khi kho kiểm định đạt, Quản trị viên chuyển khoản kèm **ảnh biên lai bắt buộc** và chờ bạn bấm xác nhận đã nhận tiền (hoặc báo khúc mắc kết nối CSKH ngay; tự động hoàn tất sau **3 ngày** nếu không có khiếu nại). Đơn gộp có voucher được tính hoàn công bằng theo tỷ lệ giá trị thực trả."
            )
        }

        if (PolicyTopic.PAYMENT_QR in policyTopics) {
            sections.add(
                "💳 **Phương thức Thanh toán & Giữ hàng VietQR 5 phút**:\n" +
                    "• **COD**: Thanh toán tiền mặt trực tiếp khi nhận và kiểm tra giày.\n" +
                    "• **Chuyển khoản VietQR**: Hệ thống tự động **khóa giữ tồn kho biến thể và lượt dùng Voucher trong 5 phút (300 giây)** kể từ lúc đặt đơn để bạn yên tâm quét mã; nếu quá 5 phút chưa thanh toán, đơn tự hủy và hoàn trả tồn kho."
            )
        }

        if (PolicyTopic.SHIPPING in policyTopics) {
            val hasFreeShip = activeVouchers.any { it.discountType == "FREE_SHIPPING" }
            val freeShipHint = if (hasFreeShip) " (Đừng quên áp mã `FREESHIP` để được giảm 30.000đ phí vận chuyển cho đơn từ 200.000đ!)." else ""
            sections.add(
                "🚚 **Phí vận chuyển & Thời gian giao hàng**:\n" +
                    "• **Giao hàng Tiêu chuẩn**: **30.000đ** – nhận hàng dự kiến trong **2 - 3 ngày**.\n" +
                    "• **Giao hàng Nhanh / Hỏa tốc**: **60.000đ** – ưu tiên xuất kho giao sớm nhất.$freeShipHint"
            )
        }

        return CatalogAnalysisResult(
            reply = sections.joinToString("\n\n"),
            recommendedProductIds = emptyList(),
            suggestedQuestions = listOf(
                "Các mẫu giày chạy bộ phù hợp",
                "Sản phẩm nào đang có giá rẻ nhất?",
                "Chân dài 25.5cm mang size mấy?"
            )
        )
    }

    private fun buildHistoryFollowUpResult(
        qAscii: String,
        targetItems: List<ProductWithVariants>,
        targetSize: String?,
        footAdvice: FootSizeAdvice?,
        colorTarget: ColorTarget?,
        sortIntent: SortIntent?,
        vouchers: List<Voucher>,
        activeCatalog: List<ProductWithVariants>,
        inStockCatalog: List<ProductWithVariants>
    ): CatalogAnalysisResult {
        if (sortIntent != null && targetItems.size >= 2) {
            val sorted = sortItemsByIntent(targetItems, sortIntent)
            val top = sorted.first()
            val price = top.product.salePrice ?: top.product.basePrice
            return CatalogAnalysisResult(
                reply = "Trong các mẫu vừa xem, nổi bật nhất theo tiêu chí của bạn là **${top.product.name}** với giá **${formatVnd(price)}** (Đánh giá ${top.product.rating}★, đã bán ${top.product.totalSoldCount} đôi).",
                recommendedProductIds = listOf(top.product.productId),
                recommendationReasons = mapOf(top.product.productId to "${formatVnd(price)} • ${top.product.rating}★"),
                recommendationExplanations = mapOf(
                    top.product.productId to buildDefaultExplanationsForProduct(top.product, activeCatalog)
                ),
                suggestedQuestions = listOf(
                    "${top.product.name} còn size 41 không?",
                    "So sánh 2 đôi trên"
                )
            )
        }

        // Hỏi về màu sắc ("Còn màu nào khác không?") hoặc hỏi size của mẫu trước đó
        val primary = targetItems.first()
        return buildSingleProductDetailResult(
            item = primary,
            targetSize = targetSize,
            footAdvice = footAdvice,
            colorTarget = colorTarget,
            vouchers = vouchers,
            activeCatalog = activeCatalog,
            inStockCatalog = inStockCatalog,
            isFollowUp = true
        )
    }

    private fun buildSingleProductDetailResult(
        item: ProductWithVariants,
        targetSize: String?,
        footAdvice: FootSizeAdvice?,
        colorTarget: ColorTarget?,
        vouchers: List<Voucher>,
        activeCatalog: List<ProductWithVariants>,
        inStockCatalog: List<ProductWithVariants>,
        isFollowUp: Boolean = false
    ): CatalogAnalysisResult {
        val p = item.product
        val price = p.salePrice ?: p.basePrice
        val activeVariants = item.variants.filter { it.stock > 0 && it.status == "ACTIVE" }
        val allColors = activeVariants.map { it.color }.distinct()

        val recIds = mutableListOf(p.productId)
        val reasons = LinkedHashMap<String, String>()
        val explanations = LinkedHashMap<String, List<String>>()
        explanations[p.productId] = buildDefaultExplanationsForProduct(p, activeCatalog)

        val sb = StringBuilder()
        if (footAdvice != null) {
            sb.appendLine(footAdvice.guidanceText)
            sb.appendLine()
        }

        val introPrefix = if (isFollowUp) "Về mẫu **${p.name}** bạn vừa hỏi" else "Thông tin chi tiết mẫu **${p.name}** (${OFFICIAL_BRAND_DISPLAY[p.brandId.lowercase()] ?: p.brandId.uppercase()})"
        sb.appendLine("$introPrefix – Giá ưu đãi: **${formatVnd(price)}** (giá gốc ${formatVnd(p.basePrice)}):")
        sb.appendLine("• **Công năng & Đệm**: ${p.purpose}; trang bị đệm **${p.cushioning ?: "tiêu chuẩn"}**, chất liệu ${p.material ?: "thoáng khí"} (${p.rating}/5★, đã bán ${p.totalSoldCount} đôi).")

        if (targetSize != null) {
            val matchingSizeVars = activeVariants.filter { it.size == targetSize }
            if (matchingSizeVars.isNotEmpty()) {
                val totalSizeStock = matchingSizeVars.sumOf { it.stock }
                reasons[p.productId] = "Còn size $targetSize ($totalSizeStock đôi)"
                val detail = matchingSizeVars.joinToString(", ") { "Màu **${it.color}** (còn **${it.stock} đôi**)" }
                sb.appendLine("• **Tồn kho Size $targetSize**: Hiện **CÒN HÀNG** – $detail.")
            } else {
                reasons[p.productId] = "Size $targetSize tạm hết"
                val otherSizes = activeVariants.joinToString(", ") { "Màu ${it.color} - Size ${it.size} (còn ${it.stock})" }
                sb.appendLine("• **Tồn kho Size $targetSize**: Rất tiếc **Size $targetSize** của mẫu này hiện **ĐÃ HẾT HÀNG**.")
                if (otherSizes.isNotEmpty()) {
                    sb.appendLine("• **Các size đang còn sẵn của ${p.name}**: $otherSizes.")
                }
                val peerWithSize = inStockCatalog.firstOrNull { cand ->
                    cand.product.productId != p.productId &&
                        cand.product.categoryId == p.categoryId &&
                        cand.variants.any { v -> v.size == targetSize && v.stock > 0 && v.status == "ACTIVE" }
                }
                if (peerWithSize != null) {
                    val peerP = peerWithSize.product
                    val peerPrice = peerP.salePrice ?: peerP.basePrice
                    recIds.add(peerP.productId)
                    reasons[peerP.productId] = "Còn size $targetSize • ${formatVnd(peerPrice)}"
                    explanations[peerP.productId] = buildDefaultExplanationsForProduct(peerP, activeCatalog)
                    sb.appendLine("• **Gợi ý cùng dòng còn sẵn Size $targetSize**: **${peerP.name}** (**${formatVnd(peerPrice)}**).")
                }
            }
        } else {
            reasons[p.productId] = "${p.brandId.uppercase()} • ${formatVnd(price)}".take(26)
            if (allColors.isNotEmpty()) {
                val colorBreakdown = activeVariants
                    .groupBy { it.color }
                    .entries
                    .joinToString("; ") { (color, vars) ->
                        "Màu **$color** (Size ${vars.joinToString(", ") { "${it.size}: còn ${it.stock}" }})"
                    }
                sb.appendLine("• **Màu sắc & Size đang sẵn kho (${allColors.size} phối màu)**: $colorBreakdown.")
            } else {
                sb.appendLine("• **Tồn kho**: Hiện mẫu này đang tạm hết hàng ở tất cả các size.")
            }
        }

        val bestVoucher = findBestApplicableVoucher(vouchers, p, price)
        if (bestVoucher != null) {
            val disc = bestVoucher.calculateDiscountAmount(price)
            sb.appendLine("• **Mã giảm giá áp dụng được**: Dùng mã `${bestVoucher.code}` giảm ngay **${formatVnd(disc)}**.")
        }

        return CatalogAnalysisResult(
            reply = sb.toString().trim(),
            recommendedProductIds = recIds,
            recommendationReasons = reasons,
            recommendationExplanations = explanations,
            suggestedQuestions = listOf(
                "So sánh ${p.name} với mẫu cùng phân khúc",
                "Chân 25.5cm mang đôi này size mấy?",
                "Chính sách đổi size trong 7 ngày"
            )
        )
    }

    private fun buildMultiFacetRecommendationResult(
        qAscii: String,
        activeCatalog: List<ProductWithVariants>,
        inStockCatalog: List<ProductWithVariants>,
        mentionedItems: List<ProductWithVariants>,
        matchedCategory: String?,
        matchedBrands: List<String>,
        budget: BudgetConstraint?,
        targetSize: String?,
        footAdvice: FootSizeAdvice?,
        features: Set<FeatureTag>,
        colorTarget: ColorTarget?,
        sortIntent: SortIntent?,
        vouchers: List<Voucher>
    ): CatalogAnalysisResult {
        val basePool = inStockCatalog.ifEmpty { activeCatalog }

        // Trường hợp đặc biệt: Hỏi danh mục "training" (tập gym) nhưng kho chưa có sản phẩm gắn categoryId="training"
        if (matchedCategory == "training" && basePool.none { it.product.categoryId.equals("training", ignoreCase = true) }) {
            val gymSuitable = basePool.filter { item ->
                val pAscii = normalizeAscii("${item.product.purpose} ${item.product.description}")
                pAscii.contains("tap luyen") ||
                    item.product.productId.contains("samba") ||
                    item.product.categoryId == "running"
            }.sortedByDescending { item ->
                var score = 0
                val pAscii = normalizeAscii("${item.product.purpose} ${item.product.description}")
                if (pAscii.contains("luyen tap") || pAscii.contains("tap luyen")) score += 30
                if (item.product.cushioning?.contains("gum", ignoreCase = true) == true) score += 25
                score
            }.take(3)

            val recIds = gymSuitable.map { it.product.productId }
            val reasons = gymSuitable.associate { item ->
                val price = item.product.salePrice ?: item.product.basePrice
                val label = if (item.product.categoryId == "lifestyle") "Đế bằng tập tạ • ${formatVnd(price)}" else "Cardio & Máy chạy • ${formatVnd(price)}"
                item.product.productId to label.take(26)
            }
            val explanations = gymSuitable.associate { it.product.productId to buildDefaultExplanationsForProduct(it.product, activeCatalog) }
            val lines = gymSuitable.joinToString("\n") { item ->
                val p = item.product
                val price = p.salePrice ?: p.basePrice
                val role = if (p.categoryId == "lifestyle") "đế cao su phẳng bám sàn, giữ trụ vững khi tập tạ/squat nhẹ" else "đệm đàn hồi thoáng khí cho bài tập cardio & chạy máy phòng gym"
                "• **${p.name}** (**${formatVnd(price)}**): Phù hợp $role."
            }
            return CatalogAnalysisResult(
                reply = "Hiện các mẫu chuyên biệt thuần Cross-Training đang cập nhật thêm đợt hàng mới, tuy nhiên để **tập gym & luyện tập hàng ngày**, SoleSense có sẵn các lựa chọn cực kỳ hiệu quả tùy theo bài tập của bạn:\n$lines\n\nBạn thiên về tập tạ đứng trụ hay chạy máy cardio để mình chốt size chuẩn cho bạn nhé?",
                recommendedProductIds = recIds,
                recommendationReasons = reasons,
                recommendationExplanations = explanations,
                suggestedQuestions = listOf(
                    "Chân 25.5cm đi size mấy?",
                    "Các mẫu giày chạy bộ phù hợp",
                    "Xem mã giảm giá hiện có"
                )
            )
        }

        // Lọc theo từng tiêu chí kết hợp
        val exactMatches = filterByFacets(
            pool = basePool,
            category = matchedCategory,
            brands = matchedBrands,
            budget = budget,
            targetSize = targetSize,
            features = features,
            colorTarget = colorTarget
        )

        // NẾU KHÔNG CÓ SẢN PHẨM KHỚP TẤT CẢ TIÊU CHÍ -> NỚI LỎNG CÓ THỨ TỰ: (1) GIÁ -> (2) MÀU -> (3) HÃNG -> (4) MỤC ĐÍCH (+ SIZE LÂN CẬN)
        if (exactMatches.isEmpty()) {
            return buildRelaxedRecommendationResult(
                basePool = basePool,
                activeCatalog = activeCatalog,
                category = matchedCategory,
                brands = matchedBrands,
                budget = budget,
                targetSize = targetSize,
                footAdvice = footAdvice,
                features = features,
                colorTarget = colorTarget,
                vouchers = vouchers
            )
        }

        // 13a. Nếu có ý định sắp xếp (Rẻ nhất / Đắt nhất / Bán chạy nhất / Đánh giá cao nhất)
        if (sortIntent != null) {
            return buildSortedSuperlativeResult(
                matches = exactMatches,
                sortIntent = sortIntent,
                matchedCategory = matchedCategory,
                matchedBrands = matchedBrands,
                footAdvice = footAdvice,
                activeCatalog = activeCatalog
            )
        }

        // 13b. Câu hỏi danh mục rộng (VD: "Các mẫu giày chạy bộ phù hợp", "Tư vấn giày đi chơi") -> Đa dạng hóa 3-4 nhóm thế mạnh!
        val isBroadCategoryQuery = matchedCategory != null &&
            matchedBrands.isEmpty() &&
            budget == null &&
            targetSize == null &&
            features.isEmpty() &&
            colorTarget == null &&
            exactMatches.size >= 3

        if (isBroadCategoryQuery) {
            return buildBroadCategoryResult(
                category = matchedCategory!!,
                matches = exactMatches,
                activeCatalog = activeCatalog,
                vouchers = vouchers
            )
        }

        // 13c. Kết quả lọc đa tiêu chí / theo chân cm / theo đặc tính chuyên sâu (chân bẹt, marathon, ngân sách, hãng, size)
        val scored = exactMatches
            .map { item -> item to scoreRelevance(item, budget, features, targetSize) }
            .sortedByDescending { it.second }
            .map { it.first }

        val topItems = if (scored.size > 4) selectDiverseShowcase(scored, maxCount = 4) else scored
        val recIds = mutableListOf<String>()
        val reasons = LinkedHashMap<String, String>()
        val explanations = LinkedHashMap<String, List<String>>()

        val sb = StringBuilder()
        if (footAdvice != null) {
            sb.appendLine(footAdvice.guidanceText)
            sb.appendLine()
        }

        val criteriaSummary = buildCriteriaSummaryPhrase(matchedCategory, matchedBrands, budget, targetSize, features, colorTarget)
        sb.appendLine("Dựa trên yêu cầu $criteriaSummary, mình lọc được **${exactMatches.size} mẫu giày** đang có sẵn hàng phù hợp nhất tại SoleSense:")

        topItems.forEach { item ->
            val p = item.product
            val price = p.salePrice ?: p.basePrice
            val sizeInfo = if (targetSize != null) {
                val sizeVars = item.variants.filter { it.size == targetSize && it.stock > 0 && it.status == "ACTIVE" }
                val totalInSize = sizeVars.sumOf { it.stock }
                val colorsInSize = sizeVars.joinToString(", ") { "${it.color} (${it.stock})" }
                "Còn **Size $targetSize**: $colorsInSize"
            } else {
                val sizes = item.variants.filter { it.stock > 0 && it.status == "ACTIVE" }.map { it.size }.distinct().sorted()
                "Sẵn size: ${sizes.joinToString(", ")}"
            }

            recIds.add(p.productId)
            val reasonBadge = when {
                FeatureTag.FLAT_FOOT in features && normalizeAscii("${p.purpose} ${p.description}").contains("chan bet") ->
                    "Chuyên chân bẹt • ${formatVnd(price)}"
                targetSize != null -> {
                    val cnt = item.variants.filter { it.size == targetSize && it.stock > 0 && it.status == "ACTIVE" }.sumOf { it.stock }
                    "Còn size $targetSize ($cnt đôi)"
                }
                budget != null -> "Trong tầm giá • ${formatVnd(price)}"
                else -> "Đánh giá ${p.rating}★ • ${formatVnd(price)}"
            }
            reasons[p.productId] = reasonBadge.take(26)
            explanations[p.productId] = buildDefaultExplanationsForProduct(p, activeCatalog)

            sb.appendLine("• **${p.name}** (**${formatVnd(price)}**) – Đệm ${p.cushioning ?: "êm ái"}, ${p.purpose.lowercase(Locale.getDefault())}. $sizeInfo.")
        }

        if (exactMatches.size > topItems.size) {
            val remainingNames = exactMatches.drop(topItems.size).joinToString(", ") { it.product.name }
            sb.appendLine("• Ngoài ra trong kho còn có: **$remainingNames** cũng đáp ứng tiêu chí trên.")
        }

        val sampleVoucher = topItems.firstOrNull()?.let { findBestApplicableVoucher(vouchers, it.product, it.product.salePrice ?: it.product.basePrice) }
        if (sampleVoucher != null && budget != null) {
            sb.appendLine("\n💡 **Mẹo tiết kiệm**: Bạn có thể áp thêm mã `${sampleVoucher.code}` khi thanh toán để tối ưu chi phí hơn nữa!")
        }

        return CatalogAnalysisResult(
            reply = sb.toString().trim(),
            recommendedProductIds = recIds,
            recommendationReasons = reasons,
            recommendationExplanations = explanations,
            suggestedQuestions = listOf(
                if (topItems.size >= 2) "So sánh ${topItems[0].product.name} và ${topItems[1].product.name}" else "Kiểm tra chi tiết biến thể màu",
                if (targetSize == null) "Chân dài 25.5cm mang size mấy?" else "Chính sách đổi size 7 ngày thế nào?",
                "Có mã giảm giá nào áp dụng được không?"
            )
        )
    }

    private fun buildBroadCategoryResult(
        category: String,
        matches: List<ProductWithVariants>,
        activeCatalog: List<ProductWithVariants>,
        vouchers: List<Voucher>
    ): CatalogAnalysisResult {
        val selected = LinkedHashMap<ProductWithVariants, Pair<String, String>>() // item -> (GroupTitle, Badge)

        if (category == "running") {
            // 1. Êm tối đa / Marathon
            matches.filter {
                val txt = normalizeAscii("${it.product.name} ${it.product.purpose} ${it.product.description}")
                txt.contains("nimbus") || txt.contains("1080") || txt.contains("marathon")
            }.maxByOrNull { it.product.rating }?.let {
                selected[it] = "Êm tối đa & Chạy đường dài" to "Siêu êm • ${formatVnd(it.product.salePrice ?: it.product.basePrice)}"
            }
            // 2. Đa năng chạy hàng ngày / Bật nảy
            matches.filter { it !in selected && (it.product.name.contains("Pegasus", true) || it.product.name.contains("Deviate", true)) }
                .maxByOrNull { it.product.totalSoldCount }?.let {
                    selected[it] = "Đa năng & Bật nảy tốc độ" to "Đa năng • ${formatVnd(it.product.salePrice ?: it.product.basePrice)}"
                }
            // 3. Giá tốt nhất / Bán chạy nhất
            matches.filter { it !in selected }
                .minByOrNull { it.product.salePrice ?: it.product.basePrice }?.let {
                    selected[it] = "Giá tiết kiệm & Bán chạy nhất" to "Giá tốt • ${formatVnd(it.product.salePrice ?: it.product.basePrice)}"
                }
            // 4. Hỗ trợ bàn chân bẹt / Ổn định cổ chân (hoặc Đĩa Carbon tốc độ)
            matches.filter {
                it !in selected && normalizeAscii("${it.product.purpose} ${it.product.description}").contains("chan bet")
            }.firstOrNull()?.let {
                selected[it] = "Hỗ trợ chân bẹt & Ổn định cổ chân" to "Chuyên chân bẹt • ${it.product.rating}★"
            }
        }

        // Bổ sung đa dạng thương hiệu/tầm giá cho tới đủ 4 mẫu (áp dụng cho cả lifestyle, basketball hoặc danh mục bất kỳ)
        if (selected.size < 4) {
            val diversified = selectDiverseShowcase(matches.filter { it !in selected.keys }, maxCount = 4 - selected.size)
            diversified.forEach { item ->
                val p = item.product
                val price = p.salePrice ?: p.basePrice
                val groupLabel = when {
                    price == matches.minOf { m -> m.product.salePrice ?: m.product.basePrice } -> "Giá dễ tiếp cận nhất"
                    p.totalSoldCount == matches.maxOf { m -> m.product.totalSoldCount } -> "Bán chạy hàng đầu"
                    p.rating >= 4.8 -> "Đánh giá xuất sắc (${p.rating}★)"
                    else -> "Phong cách ${OFFICIAL_BRAND_DISPLAY[p.brandId.lowercase()] ?: p.brandId.uppercase()}"
                }
                selected[item] = groupLabel to "${p.rating}★ • ${formatVnd(price)}"
            }
        }

        val catDisplay = OFFICIAL_CATEGORY_DISPLAY[category] ?: category
        val sb = StringBuilder()
        sb.appendLine("Tại **SoleSense** hiện có sẵn **${matches.size} mẫu ${catDisplay.lowercase(Locale.getDefault())}** chính hãng. Mình chọn lọc **${selected.size} đại diện tiêu biểu nhất** theo từng thế mạnh để bạn dễ so sánh:")

        val recIds = mutableListOf<String>()
        val reasons = LinkedHashMap<String, String>()
        val explanations = LinkedHashMap<String, List<String>>()

        selected.forEach { (item, meta) ->
            val p = item.product
            val price = p.salePrice ?: p.basePrice
            val sizes = item.variants.filter { it.stock > 0 && it.status == "ACTIVE" }.map { it.size }.distinct().sorted()
            recIds.add(p.productId)
            reasons[p.productId] = meta.second.take(26)
            explanations[p.productId] = buildDefaultExplanationsForProduct(p, activeCatalog)

            sb.appendLine("• **[${meta.first}] ${p.name}** (**${formatVnd(price)}**): Đệm ${p.cushioning ?: "cao cấp"}, ${p.purpose.lowercase(Locale.getDefault())} *(Sẵn size: ${sizes.joinToString(", ")})*.")
        }

        val others = matches.filter { it !in selected.keys }
        if (others.isNotEmpty()) {
            sb.appendLine("• **Các lựa chọn nổi bật khác cùng dòng**: ${others.joinToString(", ") { "${it.product.name} (${formatVnd(it.product.salePrice ?: it.product.basePrice)})" }}.")
        }

        val catVoucher = vouchers.firstOrNull {
            it.isCurrentlyActive() && it.scope == "CATEGORY" && it.applicableCategoryIds.any { c -> c.equals(category, true) }
        }
        if (catVoucher != null) {
            sb.appendLine("🎁 **Ưu đãi riêng**: Đừng quên áp mã `${catVoucher.code}` (${describeVoucherRule(catVoucher)})!")
        }

        sb.append("\nBạn đang ưu tiên tầm giá bao nhiêu và chiều dài chân mấy cm để mình chốt đôi vừa vặn nhất nhé?")

        val topList = selected.keys.toList()
        return CatalogAnalysisResult(
            reply = sb.toString().trim(),
            recommendedProductIds = recIds,
            recommendationReasons = reasons,
            recommendationExplanations = explanations,
            suggestedQuestions = listOf(
                if (topList.size >= 2) "So sánh ${topList[0].product.name} và ${topList[1].product.name}" else "Xem chi tiết size còn hàng",
                "Trong các đôi này đôi nào rẻ nhất?",
                "Chân dài 25.5cm mang size mấy?"
            )
        )
    }

    private fun buildSortedSuperlativeResult(
        matches: List<ProductWithVariants>,
        sortIntent: SortIntent,
        matchedCategory: String?,
        matchedBrands: List<String>,
        footAdvice: FootSizeAdvice?,
        activeCatalog: List<ProductWithVariants>
    ): CatalogAnalysisResult {
        val sorted = sortItemsByIntent(matches, sortIntent)
        val winner = sorted.first()
        val p = winner.product
        val price = p.salePrice ?: p.basePrice
        val sizes = winner.variants.filter { it.stock > 0 && it.status == "ACTIVE" }.map { it.size }.distinct().sorted()

        val scopeLabel = buildString {
            if (matchedCategory != null) append(" thuộc dòng **${OFFICIAL_CATEGORY_DISPLAY[matchedCategory] ?: matchedCategory}**")
            if (matchedBrands.isNotEmpty()) append(" của hãng **${matchedBrands.joinToString("/").uppercase()}**")
            if (isEmpty()) append(" tại **SoleSense**")
        }

        val topShow = sorted.take(2)
        val recIds = topShow.map { it.product.productId }
        val reasons = LinkedHashMap<String, String>()
        val explanations = LinkedHashMap<String, List<String>>()

        val headline = when (sortIntent) {
            SortIntent.CHEAPEST -> {
                reasons[p.productId] = "Rẻ nhất • ${formatVnd(price)}".take(26)
                val runnerUpNote = if (sorted.size > 1) {
                    val second = sorted[1].product
                    val p2 = second.salePrice ?: second.basePrice
                    reasons[second.productId] = "Giá tốt #2 • ${formatVnd(p2)}".take(26)
                    " (tiết kiệm hơn **${formatVnd(p2 - price)}** so với mẫu kế tiếp là **${second.name}** giá ${formatVnd(p2)})"
                } else ""
                "Mẫu giày có **mức giá rẻ nhất**$scopeLabel hiện tại là **${p.name}** với giá ưu đãi chỉ **${formatVnd(price)}** (giá gốc ${formatVnd(p.basePrice)})$runnerUpNote."
            }
            SortIntent.MOST_EXPENSIVE -> {
                reasons[p.productId] = "Cao cấp nhất • ${formatVnd(price)}".take(26)
                if (sorted.size > 1) {
                    val s2 = sorted[1].product
                    reasons[s2.productId] = "Cao cấp #2 • ${formatVnd(s2.salePrice ?: s2.basePrice)}".take(26)
                }
                "Mẫu giày thuộc **phân khúc cao cấp có giá cao nhất**$scopeLabel hiện tại là **${p.name}** với mức giá **${formatVnd(price)}**."
            }
            SortIntent.BEST_SELLER -> {
                reasons[p.productId] = "Bán chạy #1 (${p.totalSoldCount} đôi)".take(26)
                if (sorted.size > 1) {
                    val s2 = sorted[1].product
                    reasons[s2.productId] = "Bán chạy #2 (${s2.totalSoldCount} đôi)".take(26)
                }
                "Mẫu giày **bán chạy số 1**$scopeLabel là **${p.name}** với tổng cộng **${p.totalSoldCount} đôi đã bán** (đạt ${p.rating}/5★ từ ${p.reviewCount} đánh giá), giá hiện tại **${formatVnd(price)}**."
            }
            SortIntent.TOP_RATED -> {
                reasons[p.productId] = "Đánh giá ${p.rating}★ • ${formatVnd(price)}".take(26)
                if (sorted.size > 1) {
                    val s2 = sorted[1].product
                    reasons[s2.productId] = "Đánh giá ${s2.rating}★".take(26)
                }
                "Mẫu giày được khách hàng **đánh giá cao nhất**$scopeLabel là **${p.name}** đạt **${p.rating}/5★** (${p.reviewCount} đánh giá), giá **${formatVnd(price)}**."
            }
        }

        topShow.forEach { explanations[it.product.productId] = buildDefaultExplanationsForProduct(it.product, activeCatalog) }

        val prefix = if (footAdvice != null) "${footAdvice.guidanceText}\n\n" else ""
        return CatalogAnalysisResult(
            reply = "$prefix$headline\n\n• **Điểm nổi bật**: Trang bị ${p.cushioning ?: "đệm êm ái"}, chất liệu ${p.material ?: "bền bỉ"}, tối ưu cho ${p.purpose.lowercase(Locale.getDefault())}.\n• **Size đang còn hàng**: Size ${sizes.joinToString(", ").ifEmpty { "đang cập nhật" }}.",
            recommendedProductIds = recIds,
            recommendationReasons = reasons,
            recommendationExplanations = explanations,
            suggestedQuestions = listOf(
                "${p.name} còn size 41 không?",
                if (topShow.size >= 2) "So sánh ${topShow[0].product.name} và ${topShow[1].product.name}" else "Xem các mẫu giày chạy bộ",
                "Có mã giảm giá nào áp dụng được không?"
            )
        )
    }

    private fun buildRelaxedRecommendationResult(
        basePool: List<ProductWithVariants>,
        activeCatalog: List<ProductWithVariants>,
        category: String?,
        brands: List<String>,
        budget: BudgetConstraint?,
        targetSize: String?,
        footAdvice: FootSizeAdvice?,
        features: Set<FeatureTag>,
        colorTarget: ColorTarget?,
        vouchers: List<Voucher>
    ): CatalogAnalysisResult {
        val sb = StringBuilder()
        if (footAdvice != null) {
            sb.appendLine(footAdvice.guidanceText)
            sb.appendLine()
        }

        // Kiểm tra xem chính Size yêu cầu có hết sạch trên toàn kho không (VD: Size 38 hoặc Size 44)
        val anyInTargetSize = if (targetSize != null) {
            basePool.any { item -> item.variants.any { v -> v.size == targetSize && v.stock > 0 && v.status == "ACTIVE" } }
        } else true

        if (targetSize != null && !anyInTargetSize) {
            val allAvailableSizes = basePool.flatMap { it.variants }
                .filter { it.stock > 0 && it.status == "ACTIVE" }
                .map { it.size }
                .distinct()
                .sorted()
            val reqInt = targetSize.toIntOrNull() ?: 41
            val closestSize = allAvailableSizes
                .mapNotNull { s -> s.toIntOrNull()?.let { s to abs(it - reqInt) } }
                .minByOrNull { it.second }
                ?.first

            val neighborItems = if (closestSize != null) {
                filterByFacets(basePool, category, brands, budget, closestSize, emptySet(), null)
                    .ifEmpty {
                        basePool.filter { item ->
                            item.variants.any { v -> v.size == closestSize && v.stock > 0 && v.status == "ACTIVE" }
                        }
                    }.take(3)
            } else emptyList()

            val recIds = neighborItems.map { it.product.productId }
            val reasons = neighborItems.associate { item ->
                item.product.productId to "Sẵn size lân cận $closestSize".take(26)
            }
            val explanations = neighborItems.associate { item ->
                item.product.productId to buildDefaultExplanationsForProduct(item.product, activeCatalog)
            }

            sb.appendLine("Hiện tại các mẫu giày trong kho SoleSense đang **tạm hết Size $targetSize EU** (các size đang sẵn hàng giao ngay gồm: **Size ${allAvailableSizes.joinToString(", ")}**).")
            if (closestSize != null && neighborItems.isNotEmpty()) {
                sb.appendLine("\nĐể bạn tham khảo ngay, ở size kế cận gần nhất là **Size $closestSize EU** hiện đang có sẵn:")
                neighborItems.forEach { item ->
                    val p = item.product
                    val price = p.salePrice ?: p.basePrice
                    val vCnt = item.variants.filter { it.size == closestSize && it.stock > 0 && it.status == "ACTIVE" }.sumOf { it.stock }
                    sb.appendLine("• **${p.name}** (**${formatVnd(price)}**) – Còn **$vCnt đôi** Size $closestSize (${p.cushioning ?: "đệm êm"}). ")
                }
            }
            sb.append("\nBạn có muốn nới điều kiện sang **Size ${closestSize ?: allAvailableSizes.firstOrNull() ?: "41"}** hoặc nhờ nhân viên kiểm tra lịch nhập hàng Size $targetSize không?")

            return CatalogAnalysisResult(
                reply = sb.toString().trim(),
                recommendedProductIds = recIds,
                recommendationReasons = reasons,
                recommendationExplanations = explanations,
                suggestedQuestions = allAvailableSizes.take(3).map { "Xem các mẫu còn size $it" }
            )
        }

        // Thử nới lỏng theo đúng thứ tự ưu tiên: (1) Giá -> (2) Màu sắc -> (3) Thương hiệu -> (4) Mục đích sử dụng
        val relaxPrice = if (budget != null) {
            filterByFacets(basePool, category, brands, null, targetSize, features, colorTarget)
                .sortedBy { it.product.salePrice ?: it.product.basePrice }
        } else emptyList()

        val relaxColor = if (relaxPrice.isEmpty() && colorTarget != null) {
            filterByFacets(basePool, category, brands, budget, targetSize, features, null)
        } else emptyList()

        val relaxBrand = if (relaxPrice.isEmpty() && relaxColor.isEmpty() && matchedBrandsNotEmpty(brands)) {
            filterByFacets(basePool, category, emptyList(), budget, targetSize, features, colorTarget)
        } else emptyList()

        val relaxPurpose = if (relaxPrice.isEmpty() && relaxColor.isEmpty() && relaxBrand.isEmpty()) {
            filterByFacets(basePool, null, emptyList(), budget, targetSize, emptySet(), null)
                .ifEmpty { basePool.sortedBy { it.product.salePrice ?: it.product.basePrice } }
        } else emptyList()

        val chosenPool: List<ProductWithVariants>
        val relaxedReasonIntro: String

        when {
            relaxPrice.isNotEmpty() -> {
                chosenPool = relaxPrice.take(3)
                val cheapestMatch = chosenPool.first().product
                val cheapestPrice = cheapestMatch.salePrice ?: cheapestMatch.basePrice
                val reqBudgetText = budget?.maxVnd?.let { formatVnd(it) } ?: budget?.targetVnd?.let { formatVnd(it) } ?: "yêu cầu"
                val bestVoucher = findBestApplicableVoucher(vouchers, cheapestMatch, cheapestPrice)
                val voucherTip = if (bestVoucher != null) {
                    val afterDiscount = (cheapestPrice - bestVoucher.calculateDiscountAmount(cheapestPrice)).coerceAtLeast(0.0)
                    " (nếu áp mã `${bestVoucher.code}`, giá thực trả chỉ còn **${formatVnd(afterDiscount)}**!)"
                } else ""
                relaxedReasonIntro = "Hiện tại chưa có mẫu nào thỏa mãn đồng thời mức giá **$reqBudgetText** cùng các tiêu chí bạn chọn (mức giá thấp nhất khớp tiêu chí là **${formatVnd(cheapestPrice)}** của **${cheapestMatch.name}**$voucherTip).\n\nTheo thứ tự ưu tiên nới lỏng điều kiện **(1) Giá -> (2) Màu sắc -> (3) Thương hiệu -> (4) Mục đích sử dụng**, mình gợi ý các mẫu sát ngân sách nhất:"
            }
            relaxColor.isNotEmpty() -> {
                chosenPool = relaxColor.take(3)
                relaxedReasonIntro = "Hiện tại phối **Màu ${colorTarget?.labelVi}** theo tiêu chí bạn chọn đang tạm hết. Theo thứ tự ưu tiên nới lỏng **(1) Giá -> (2) Màu sắc**, bạn tham khảo các phối màu đang sẵn kho sau nhé:"
            }
            relaxBrand.isNotEmpty() -> {
                chosenPool = relaxBrand.take(3)
                relaxedReasonIntro = "Hiện hãng **${brands.joinToString("/").uppercase()}** chưa có sẵn mẫu khớp trọn tiêu chí trên trong kho. Nếu nới lỏng điều kiện **(3) Thương hiệu**, các hãng chính hãng khác tại SoleSense có mẫu cực kỳ vừa vặn:"
            }
            else -> {
                chosenPool = relaxPurpose.take(3)
                relaxedReasonIntro = "Hiện chưa có sản phẩm khớp đồng thời toàn bộ điều kiện bạn đặt ra. Bạn có muốn nới lỏng điều kiện theo thứ tự **(1) Giá -> (2) Màu sắc -> (3) Thương hiệu -> (4) Mục đích sử dụng** để tham khảo các mẫu sẵn hàng tốt nhất dưới đây không?"
            }
        }

        sb.appendLine(relaxedReasonIntro)
        val recIds = mutableListOf<String>()
        val reasons = LinkedHashMap<String, String>()
        val explanations = LinkedHashMap<String, List<String>>()

        chosenPool.forEach { item ->
            val p = item.product
            val price = p.salePrice ?: p.basePrice
            recIds.add(p.productId)
            reasons[p.productId] = "Gợi ý sát nhất • ${formatVnd(price)}".take(26)
            explanations[p.productId] = buildDefaultExplanationsForProduct(p, activeCatalog)
            sb.appendLine("• **${p.name}** (**${formatVnd(price)}**) – ${p.purpose}, đệm ${p.cushioning ?: "êm ái"}.")
        }

        return CatalogAnalysisResult(
            reply = sb.toString().trim(),
            recommendedProductIds = recIds,
            recommendationReasons = reasons,
            recommendationExplanations = explanations,
            suggestedQuestions = listOf(
                "Xem mã giảm giá Voucher để giảm thêm",
                "Sản phẩm nào đang có giá rẻ nhất?",
                "Gặp nhân viên tư vấn thêm"
            )
        )
    }

    private fun matchedBrandsNotEmpty(brands: List<String>): Boolean = brands.isNotEmpty()

    // =========================================================================
    // 7. HÀM HỖ TRỢ LỌC, CHẤM ĐIỂM & NHẬN DIỆN Ý ĐỊNH
    // =========================================================================

    private fun filterByFacets(
        pool: List<ProductWithVariants>,
        category: String?,
        brands: List<String>,
        budget: BudgetConstraint?,
        targetSize: String?,
        features: Set<FeatureTag>,
        colorTarget: ColorTarget?
    ): List<ProductWithVariants> {
        return pool.filter { item ->
            val p = item.product
            val price = p.salePrice ?: p.basePrice

            val categoryOk = category == null || p.categoryId.equals(category, ignoreCase = true)
            val brandOk = brands.isEmpty() || p.brandId.lowercase(Locale.ROOT) in brands
            val budgetOk = when (budget?.mode) {
                null -> true
                BudgetMode.UNDER -> price <= (budget.maxVnd ?: Double.MAX_VALUE)
                BudgetMode.OVER -> price >= (budget.minVnd ?: 0.0)
                BudgetMode.RANGE -> price >= (budget.minVnd ?: 0.0) && price <= (budget.maxVnd ?: Double.MAX_VALUE)
                BudgetMode.AROUND -> price <= (budget.maxVnd ?: Double.MAX_VALUE)
            }
            val sizeAndColorOk = if (targetSize != null || colorTarget != null) {
                item.variants.any { v ->
                    v.stock > 0 &&
                        v.status == "ACTIVE" &&
                        (targetSize == null || v.size == targetSize) &&
                        (colorTarget == null || colorTarget.keywordsAscii.any { kw -> normalizeAscii(v.color).contains(kw) })
                }
            } else true

            val featureOk = if (FeatureTag.FLAT_FOOT in features) {
                val blob = normalizeAscii("${p.purpose} ${p.description} ${p.cushioning.orEmpty()}")
                blob.contains("chan bet") || blob.contains("guidance") || blob.contains("on dinh") || blob.contains("torsion")
            } else true

            categoryOk && brandOk && budgetOk && sizeAndColorOk && featureOk
        }
    }

    private fun scoreRelevance(
        item: ProductWithVariants,
        budget: BudgetConstraint?,
        features: Set<FeatureTag>,
        targetSize: String?
    ): Double {
        val p = item.product
        val price = p.salePrice ?: p.basePrice
        val blob = normalizeAscii("${p.name} ${p.purpose} ${p.description} ${p.cushioning.orEmpty()}")

        var score = p.rating * 10.0 + (p.totalSoldCount.coerceAtMost(2500) / 250.0)

        if (FeatureTag.FLAT_FOOT in features) {
            if (blob.contains("chan bet") || blob.contains("4d guidance")) score += 80.0
            else if (blob.contains("torsion") || blob.contains("on dinh")) score += 20.0
        }
        if (FeatureTag.MARATHON in features && (blob.contains("marathon") || blob.contains("42km") || blob.contains("21km"))) {
            score += 45.0
        }
        if (FeatureTag.MAX_CUSHION in features && (blob.contains("em nhat") || blob.contains("sieu em") || blob.contains("phuc hoi") || blob.contains("boost") || blob.contains("fresh foam") || blob.contains("puregel"))) {
            score += 35.0
        }
        if (FeatureTag.SPEED_CARBON in features && (blob.contains("carbon") || blob.contains("innoplate") || blob.contains("zoomx") || blob.contains("air zoom"))) {
            score += 40.0
        }
        if (FeatureTag.CLASSIC_RETRO in features && (blob.contains("co dien") || blob.contains("retro") || blob.contains("vintage"))) {
            score += 30.0
        }
        if (FeatureTag.DAILY_SCHOOL in features && (blob.contains("di hoc") || blob.contains("sinh vien") || blob.contains("di choi") || blob.contains("hang ngay"))) {
            score += 25.0
        }
        if (budget?.targetVnd != null) {
            if (price <= budget.targetVnd) score += 15.0
            val distRatio = abs(price - budget.targetVnd) / budget.targetVnd.coerceAtLeast(1.0)
            score -= distRatio * 8.0
        }
        if (targetSize != null) {
            val stockInSize = item.variants.filter { it.size == targetSize && it.stock > 0 && it.status == "ACTIVE" }.sumOf { it.stock }
            if (stockInSize > 0) score += 10.0
        }
        return score
    }

    private fun selectDiverseShowcase(
        items: List<ProductWithVariants>,
        maxCount: Int
    ): List<ProductWithVariants> {
        if (items.size <= maxCount) return items
        val chosen = mutableListOf<ProductWithVariants>()
        val usedBrands = mutableSetOf<String>()
        for (item in items) {
            if (chosen.size >= maxCount) break
            if (usedBrands.add(item.product.brandId.lowercase(Locale.ROOT))) {
                chosen.add(item)
            }
        }
        for (item in items) {
            if (chosen.size >= maxCount) break
            if (item !in chosen) chosen.add(item)
        }
        return chosen
    }

    private fun sortItemsByIntent(
        items: List<ProductWithVariants>,
        sortIntent: SortIntent
    ): List<ProductWithVariants> {
        return when (sortIntent) {
            SortIntent.CHEAPEST -> items.sortedBy { it.product.salePrice ?: it.product.basePrice }
            SortIntent.MOST_EXPENSIVE -> items.sortedByDescending { it.product.salePrice ?: it.product.basePrice }
            SortIntent.BEST_SELLER -> items.sortedByDescending { it.product.totalSoldCount }
            SortIntent.TOP_RATED -> items.sortedWith(
                compareByDescending<ProductWithVariants> { it.product.rating }
                    .thenByDescending { it.product.reviewCount }
            )
        }
    }

    private fun findBestApplicableVoucher(
        vouchers: List<Voucher>,
        product: Product,
        price: Double
    ): Voucher? {
        return vouchers
            .filter { v ->
                v.isCurrentlyActive() &&
                    v.targetAudience == "ALL" &&
                    v.discountType != "FREE_SHIPPING" &&
                    price >= v.minOrderValue &&
                    when (v.scope.uppercase(Locale.ROOT)) {
                        "CATEGORY" -> v.applicableCategoryIds.any { it.equals(product.categoryId, ignoreCase = true) }
                        "BRAND" -> v.applicableBrandIds.any { it.equals(product.brandId, ignoreCase = true) }
                        "PRODUCT" -> product.productId in v.applicableProductIds
                        else -> true
                    }
            }
            .maxByOrNull { it.calculateDiscountAmount(price) }
    }

    private fun resolveHistoryContextProducts(
        qAscii: String,
        recentMessages: List<Message>,
        activeCatalog: List<ProductWithVariants>
    ): List<ProductWithVariants> {
        if (recentMessages.isEmpty()) return emptyList()
        val byId = activeCatalog.associateBy { it.product.productId }

        val lastAiRecItems = recentMessages
            .asReversed()
            .firstOrNull { it.senderType == "AI" && it.recommendedProductIds.isNotEmpty() }
            ?.recommendedProductIds
            ?.mapNotNull { byId[it] }
            .orEmpty()

        val candidateList = if (lastAiRecItems.isNotEmpty()) {
            lastAiRecItems
        } else {
            recentMessages.asReversed()
                .flatMap { msg ->
                    val pinned = msg.productId?.let { byId[it] }
                    listOfNotNull(pinned) + findMentionedProducts(msg.content, activeCatalog)
                }
                .distinctBy { it.product.productId }
        }
        if (candidateList.isEmpty()) return emptyList()

        return when {
            Regex("""\b(doi dau|doi dau tien|mau dau|mau dau tien|doi thu nhat|doi so 1|mau so 1)\b""").containsMatchIn(qAscii) ->
                listOf(candidateList.first())
            Regex("""\b(doi thu 2|doi thu hai|mau thu 2|mau thu hai|doi so 2|mau so 2)\b""").containsMatchIn(qAscii) ->
                listOfNotNull(candidateList.getOrNull(1) ?: candidateList.firstOrNull())
            Regex("""\b(doi thu 3|doi thu ba|mau thu 3|mau thu ba|doi so 3)\b""").containsMatchIn(qAscii) ->
                listOfNotNull(candidateList.getOrNull(2) ?: candidateList.lastOrNull())
            Regex("""\b(doi cuoi|mau cuoi)\b""").containsMatchIn(qAscii) ->
                listOf(candidateList.last())
            Regex("""\b(2 doi|hai doi)\b""").containsMatchIn(qAscii) ->
                candidateList.take(2)
            else -> candidateList
        }
    }

    private fun isReferencingPreviousTurn(qAscii: String): Boolean {
        return Regex(
            """\b(doi dau|mau dau|doi thu|mau thu|doi cuoi|mau cuoi|doi nay|mau nay|doi do|mau do|doi tren|mau tren|2 doi tren|hai doi tren|con mau nao|mau nao khac|con size)\b"""
        ).containsMatchIn(qAscii)
    }

    private fun isEndingConversation(qAscii: String): Boolean {
        return qAscii.contains("ket thuc") ||
            qAscii.contains("tam biet") ||
            qAscii == "bye" ||
            qAscii.startsWith("bye ") ||
            qAscii.contains("dung tro chuyen") ||
            qAscii.contains("xong roi") ||
            qAscii.contains("khong hoi nua")
    }

    private fun isPureGreeting(qAscii: String): Boolean {
        return qAscii in setOf(
            "alo", "hi", "hello", "chao", "xin chao", "chao shop", "chao ban", "ai do", "shop oi", "ad oi"
        )
    }

    private fun isPureThanks(qAscii: String): Boolean {
        return qAscii in setOf(
            "cam on", "cam on shop", "cam on ban", "cam on nhe", "thanks", "thank you", "thank", "ok", "oke", "ok shop", "da hieu"
        )
    }

    private fun detectComparisonIntent(qAscii: String): Boolean {
        return qAscii.contains("so sanh") ||
            qAscii.contains("khac nhau") ||
            qAscii.contains("khac gi") ||
            qAscii.contains("so voi") ||
            Regex("""\bvs\b""").containsMatchIn(qAscii) ||
            qAscii.contains("chon doi nao") ||
            qAscii.contains("mua doi nao") ||
            qAscii.contains("doi nao em hon") ||
            qAscii.contains("doi nao tot hon") ||
            qAscii.contains("doi nao nhe hon") ||
            qAscii.contains("doi nao ben hon")
    }

    private fun extractFootSizeAdvice(qAscii: String): FootSizeAdvice? {
        val cmMatch = Regex("""(\d{2}(?:[.,]\d{1,2})?)\s*cm\b""").find(qAscii) ?: return null
        val cm = cmMatch.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        if (cm !in 19.0..33.0) return null
        val isWide = qAscii.contains("chan be") ||
            qAscii.contains("be ngang") ||
            qAscii.contains("ban chan day") ||
            qAscii.contains("mu ban chan cao") ||
            qAscii.contains("chan map")
        val isNarrow = qAscii.contains("chan thon") ||
            qAscii.contains("chan gay") ||
            qAscii.contains("nho ngang")
        return adviseFootSize(cm, isWideFoot = isWide, isNarrowFoot = isNarrow)
    }

    private fun extractExplicitEuSize(qAscii: String): String? {
        val m = Regex("""\b(?:size|sz|co)\s*(\d{2})\b""").find(qAscii) ?: return null
        val s = m.groupValues[1].toIntOrNull() ?: return null
        return if (s in 34..48) s.toString() else null
    }

    private fun extractBrands(qAscii: String): List<String> {
        val found = mutableListOf<String>()
        for ((brandId, aliases) in BRAND_ALIASES) {
            val matched = aliases.any { alias ->
                Regex("""(?<![a-z0-9])${Regex.escape(alias)}(?![a-z0-9])""").containsMatchIn(qAscii)
            }
            if (matched) found.add(brandId)
        }
        return found
    }

    private fun extractCategory(qAscii: String): String? {
        return when {
            qAscii.contains("bong ro") || qAscii.contains("basketball") -> "basketball"
            qAscii.contains("tap gym") || qAscii.contains("phong gym") || qAscii.contains("tap ta") ||
                qAscii.contains("the hinh") || qAscii.contains("cross training") || qAscii.contains("giay tap luyen") -> "training"
            qAscii.contains("chay bo") || qAscii.contains("marathon") || qAscii.contains("running") ||
                qAscii.contains("chay duong dai") || qAscii.contains("chay nhua") || qAscii.contains("giay chay") -> "running"
            qAscii.contains("di choi") || qAscii.contains("di hoc") || qAscii.contains("dao pho") ||
                qAscii.contains("thoi trang") || qAscii.contains("lifestyle") || qAscii.contains("streetwear") ||
                qAscii.contains("phoi do") || qAscii.contains("sinh vien") -> "lifestyle"
            else -> null
        }
    }

    private fun extractFeatureTags(qAscii: String): Set<FeatureTag> {
        val tags = mutableSetOf<FeatureTag>()
        if (qAscii.contains("chan bet") || qAscii.contains("sup vom") || qAscii.contains("lat co chan") || qAscii.contains("overpronation")) {
            tags.add(FeatureTag.FLAT_FOOT)
        }
        if (qAscii.contains("marathon") || qAscii.contains("21km") || qAscii.contains("42km") || qAscii.contains("cu ly dai") || qAscii.contains("duong dai")) {
            tags.add(FeatureTag.MARATHON)
        }
        if (qAscii.contains("phuc hoi") || qAscii.contains("sieu em") || qAscii.contains("em chan") || qAscii.contains("em nhat") || qAscii.contains("khop goi") || qAscii.contains("dau goi")) {
            tags.add(FeatureTag.MAX_CUSHION)
        }
        if (qAscii.contains("carbon") || qAscii.contains("toc do") || qAscii.contains("but toc") || qAscii.contains("bat nay")) {
            tags.add(FeatureTag.SPEED_CARBON)
        }
        if (qAscii.contains("co dien") || qAscii.contains("retro") || qAscii.contains("vintage")) {
            tags.add(FeatureTag.CLASSIC_RETRO)
        }
        if (qAscii.contains("di hoc") || qAscii.contains("sinh vien") || qAscii.contains("di choi") || qAscii.contains("di lam")) {
            tags.add(FeatureTag.DAILY_SCHOOL)
        }
        return tags
    }

    private fun extractColorTarget(qAscii: String): ColorTarget? {
        if (!qAscii.contains("mau ") && !qAscii.contains("phoi mau")) return null
        return COLOR_TARGETS.firstOrNull { ct ->
            ct.keywordsAscii.any { kw -> Regex("""\bmau\s+$kw\b""").containsMatchIn(qAscii) }
        }
    }

    private fun extractSortIntent(qAscii: String): SortIntent? {
        return when {
            qAscii.contains("re nhat") || qAscii.contains("gia thap nhat") || qAscii.contains("mem nhat") || qAscii.contains("tiet kiem nhat") -> SortIntent.CHEAPEST
            qAscii.contains("dat nhat") || qAscii.contains("gia cao nhat") || qAscii.contains("mac nhat") || qAscii.contains("cao cap nhat") -> SortIntent.MOST_EXPENSIVE
            qAscii.contains("ban chay nhat") || qAscii.contains("ban chay") || qAscii.contains("mua nhieu nhat") || qAscii.contains("pho bien nhat") -> SortIntent.BEST_SELLER
            qAscii.contains("danh gia cao nhat") || qAscii.contains("nhieu sao nhat") || qAscii.contains("review tot nhat") -> SortIntent.TOP_RATED
            else -> null
        }
    }

    private fun extractPolicyTopics(qAscii: String): Set<PolicyTopic> {
        val topics = mutableSetOf<PolicyTopic>()
        if (qAscii.contains("doi tra") || qAscii.contains("doi size") || qAscii.contains("tra hang") ||
            qAscii.contains("hoan tien") || qAscii.contains("bao hanh") || qAscii.contains("khong vua")
        ) {
            topics.add(PolicyTopic.EXCHANGE_RETURN)
        }
        if (qAscii.contains("vietqr") || qAscii.contains("ma qr") || qAscii.contains("quet qr") ||
            qAscii.contains("chuyen khoan") || qAscii.contains("thanh toan") || qAscii.contains("cod") ||
            qAscii.contains("giu hang") || qAscii.contains("5 phut")
        ) {
            topics.add(PolicyTopic.PAYMENT_QR)
        }
        if (qAscii.contains("phi ship") || qAscii.contains("van chuyen") || qAscii.contains("giao hang") ||
            qAscii.contains("tien ship") || qAscii.contains("hoa toc") || qAscii.contains("may ngay nhan") ||
            qAscii.contains("bao lau nhan")
        ) {
            topics.add(PolicyTopic.SHIPPING)
        }
        return topics
    }

    private fun detectVoucherIntent(qAscii: String, vouchers: List<Voucher>): Boolean {
        if (qAscii.contains("voucher") || qAscii.contains("ma giam") || qAscii.contains("giam gia") ||
            qAscii.contains("khuyen mai") || qAscii.contains("uu dai") || qAscii.contains("freeship")
        ) {
            return true
        }
        return vouchers.any { v ->
            v.code.length >= 4 && Regex("""(?<![a-z0-9])${Regex.escape(v.code.lowercase(Locale.ROOT))}(?![a-z0-9])""").containsMatchIn(qAscii)
        }
    }

    private fun detectStoreOverviewIntent(qAscii: String): Boolean {
        return qAscii.contains("bao nhieu san pham") ||
            qAscii.contains("may san pham") ||
            qAscii.contains("bao nhieu doi") ||
            qAscii.contains("bao nhieu mau") ||
            qAscii.contains("co nhung san pham nao") ||
            qAscii.contains("danh sach san pham") ||
            qAscii.contains("tat ca san pham") ||
            qAscii.contains("co nhung hang nao") ||
            qAscii.contains("bao nhieu hang") ||
            qAscii.contains("may hang") ||
            qAscii.contains("may thuong hieu") ||
            qAscii.contains("bao nhieu thuong hieu") ||
            qAscii.contains("shop co gi") ||
            qAscii.contains("cua hang co gi")
    }

    private fun containsAnyShoeOrStoreKeyword(qAscii: String): Boolean {
        val keywords = listOf(
            "giay", "sneaker", "chay", "di bo", "the thao", "size", "chan", "form",
            "dem", "de giay", "tat", "vo", "shop", "cua hang", "solesense", "don hang", "dat hang"
        )
        return keywords.any { kw -> Regex("""(?<![a-z0-9])$kw(?![a-z0-9])""").containsMatchIn(qAscii) }
    }

    private fun buildCriteriaSummaryPhrase(
        category: String?,
        brands: List<String>,
        budget: BudgetConstraint?,
        targetSize: String?,
        features: Set<FeatureTag>,
        colorTarget: ColorTarget?
    ): String {
        val parts = mutableListOf<String>()
        if (category != null) parts.add("**${OFFICIAL_CATEGORY_DISPLAY[category] ?: category}**")
        if (brands.isNotEmpty()) parts.add("hãng **${brands.joinToString("/") { OFFICIAL_BRAND_DISPLAY[it] ?: it.uppercase() }}**")
        if (FeatureTag.FLAT_FOOT in features) parts.add("**hỗ trợ bàn chân bẹt**")
        if (FeatureTag.MARATHON in features) parts.add("**chạy đường dài / marathon**")
        if (colorTarget != null) parts.add("màu **${colorTarget.labelVi}**")
        if (targetSize != null) parts.add("**Size $targetSize EU**")
        if (budget != null) {
            val bText = when (budget.mode) {
                BudgetMode.UNDER -> "dưới **${formatVnd(budget.maxVnd ?: 0.0)}**"
                BudgetMode.OVER -> "trên **${formatVnd(budget.minVnd ?: 0.0)}**"
                BudgetMode.RANGE -> "từ **${formatVnd(budget.minVnd ?: 0.0)}** đến **${formatVnd(budget.maxVnd ?: 0.0)}**"
                BudgetMode.AROUND -> "tầm **${formatVnd(budget.targetVnd ?: budget.maxVnd ?: 0.0)}**"
            }
            parts.add("ngân sách $bText")
        }
        return if (parts.isNotEmpty()) parts.joinToString(", ") else "của bạn"
    }

    // =========================================================================
    // 8. SIMPLE RECURSIVE-DESCENT JSON PARSER (PURE KOTLIN, ZERO ANDROID STUBS)
    // =========================================================================

    private class SimpleJsonParser(private val src: String) {
        private var pos = 0

        fun parseObjectOrNull(): Map<String, Any?>? {
            return try {
                skipWs()
                if (pos < src.length && src[pos] == '{') parseObject() else null
            } catch (_: Exception) {
                null
            }
        }

        private fun parseValue(): Any? {
            skipWs()
            if (pos >= src.length) throw IllegalArgumentException("Unexpected EOF")
            return when (src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't', 'f' -> parseBoolean()
                'n' -> parseNull()
                else -> parseNumber()
            }
        }

        private fun parseObject(): Map<String, Any?> {
            expect('{')
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (peek('}')) {
                pos++
                return map
            }
            while (pos < src.length) {
                skipWs()
                if (peek('}')) {
                    pos++
                    break
                }
                val key = parseString()
                skipWs()
                expect(':')
                val value = parseValue()
                map[key] = value
                skipWs()
                if (peek(',')) {
                    pos++
                } else if (peek('}')) {
                    pos++
                    break
                } else {
                    break
                }
            }
            return map
        }

        private fun parseArray(): List<Any?> {
            expect('[')
            val list = ArrayList<Any?>()
            skipWs()
            if (peek(']')) {
                pos++
                return list
            }
            while (pos < src.length) {
                skipWs()
                if (peek(']')) {
                    pos++
                    break
                }
                list.add(parseValue())
                skipWs()
                if (peek(',')) {
                    pos++
                } else if (peek(']')) {
                    pos++
                    break
                } else {
                    break
                }
            }
            return list
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                if (c == '"') return sb.toString()
                if (c == '\\' && pos < src.length) {
                    when (val esc = src[pos++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 <= src.length) {
                                val hex = src.substring(pos, pos + 4)
                                sb.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(c)
                }
            }
            return sb.toString()
        }

        private fun parseBoolean(): Boolean {
            return if (src.startsWith("true", pos)) {
                pos += 4
                true
            } else {
                pos += 5
                false
            }
        }

        private fun parseNull(): Any? {
            pos += 4
            return null
        }

        private fun parseNumber(): Number {
            val start = pos
            while (pos < src.length && src[pos] in "-+0123456789.eE") pos++
            val token = src.substring(start, pos)
            return if ('.' in token || 'e' in token || 'E' in token) {
                token.toDoubleOrNull() ?: 0.0
            } else {
                token.toLongOrNull() ?: 0L
            }
        }

        private fun skipWs() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        private fun peek(ch: Char): Boolean = pos < src.length && src[pos] == ch

        private fun expect(ch: Char) {
            skipWs()
            if (pos >= src.length || src[pos] != ch) {
                throw IllegalArgumentException("Expected '$ch' at $pos")
            }
            pos++
        }
    }
}
