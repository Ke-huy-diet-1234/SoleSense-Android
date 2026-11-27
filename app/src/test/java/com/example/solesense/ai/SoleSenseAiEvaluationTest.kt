package com.example.solesense.ai

import com.example.solesense.model.catalog.Brand
import com.example.solesense.model.catalog.Category
import com.example.solesense.model.catalog.Product
import com.example.solesense.model.catalog.Variant
import com.example.solesense.model.chat.Message
import com.example.solesense.model.order.Voucher
import com.example.solesense.repository.ProductWithVariants
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Date

/**
 * Bộ kiểm thử tự vấn - đánh giá chất lượng SoleSense AI (36 kịch bản thực tế).
 *
 * Dữ liệu fixture mô phỏng chính xác 13 sản phẩm, 47 biến thể, 7 thương hiệu, 4 danh mục
 * và 11 voucher (5+1 đang hoạt động + 5 mã hết hạn/hết lượt/chưa diễn ra/đã tắt) từ DatabaseSeeder.kt.
 */
class SoleSenseAiEvaluationTest {

    private lateinit var catalog: List<ProductWithVariants>
    private lateinit var brands: List<Brand>
    private lateinit var categories: List<Category>
    private lateinit var vouchers: List<Voucher>
    private lateinit var validProductIds: Set<String>

    @Before
    fun setUp() {
        val nowMs = System.currentTimeMillis()
        val now = Timestamp(Date(nowMs))
        val yesterday = Timestamp(Date(nowMs - 24L * 3600 * 1000))
        val oneMonthAgo = Timestamp(Date(nowMs - 30L * 24 * 3600 * 1000))
        val oneMonthLater = Timestamp(Date(nowMs + 30L * 24 * 3600 * 1000))
        val twoMonthsLater = Timestamp(Date(nowMs + 60L * 24 * 3600 * 1000))

        brands = listOf(
            Brand(brandId = "nike", name = "Nike", status = "ACTIVE"),
            Brand(brandId = "adidas", name = "Adidas", status = "ACTIVE"),
            Brand(brandId = "asics", name = "Asics", status = "ACTIVE"),
            Brand(brandId = "newbalance", name = "New Balance", status = "ACTIVE"),
            Brand(brandId = "converse", name = "Converse", status = "ACTIVE"),
            Brand(brandId = "puma", name = "Puma", status = "ACTIVE"),
            Brand(brandId = "reebok", name = "Reebok", status = "ACTIVE")
        )

        categories = listOf(
            Category(categoryId = "running", name = "Giày Chạy Bộ", status = "ACTIVE"),
            Category(categoryId = "lifestyle", name = "Giày Thời Trang", status = "ACTIVE"),
            Category(categoryId = "basketball", name = "Giày Bóng Rổ", status = "ACTIVE"),
            Category(categoryId = "training", name = "Giày Tập Luyện", status = "ACTIVE")
        )

        vouchers = listOf(
            Voucher(
                voucherId = "vc_sole200", code = "SOLE200", name = "Khuyến mãi SoleSense 200K",
                discountType = "FIXED", discountValue = 200_000.0, minOrderValue = 1_000_000.0,
                scope = "ALL", targetAudience = "ALL", usageLimit = 100, usedCount = 15,
                startAt = oneMonthAgo, endAt = oneMonthLater, isEnabled = true
            ),
            Voucher(
                voucherId = "vc_sole10", code = "SOLE10", name = "Ưu đãi thành viên 10%",
                discountType = "PERCENT", discountValue = 10.0, maxDiscountAmount = 300_000.0,
                minOrderValue = 1_000_000.0, scope = "ALL", targetAudience = "ALL", usageLimit = 150, usedCount = 18,
                startAt = oneMonthAgo, endAt = oneMonthLater, isEnabled = true
            ),
            Voucher(
                voucherId = "vc_freeship", code = "FREESHIP", name = "Miễn phí vận chuyển",
                discountType = "FREE_SHIPPING", discountValue = 30_000.0, maxDiscountAmount = 30_000.0,
                minOrderValue = 200_000.0, scope = "ALL", targetAudience = "ALL", usageLimit = 500, usedCount = 65,
                startAt = oneMonthAgo, endAt = oneMonthLater, isEnabled = true
            ),
            Voucher(
                voucherId = "vc_running15", code = "RUNNING15", name = "Voucher Giày chạy bộ 15%",
                discountType = "PERCENT", discountValue = 15.0, maxDiscountAmount = 500_000.0,
                minOrderValue = 500_000.0, scope = "CATEGORY", applicableCategoryIds = listOf("running"),
                targetAudience = "ALL", usageLimit = 80, usedCount = 12,
                startAt = oneMonthAgo, endAt = oneMonthLater, isEnabled = true
            ),
            Voucher(
                voucherId = "vc_welcome50", code = "WELCOME50", name = "Chào bạn mới 50K",
                discountType = "FIXED", discountValue = 50_000.0, minOrderValue = 300_000.0,
                scope = "ALL", targetAudience = "NEW_CUSTOMER", usageLimit = 200, usedCount = 5,
                startAt = oneMonthAgo, endAt = oneMonthLater, isEnabled = true
            ),
            Voucher(
                voucherId = "vc_vip1trieu", code = "VIP1TRIEU", name = "Vip Diamond Giảm 1 Triệu",
                discountType = "FIXED", discountValue = 1_000_000.0, minOrderValue = 10_000_000.0,
                scope = "ALL", targetAudience = "ALL", usageLimit = 20, usedCount = 2,
                startAt = oneMonthAgo, endAt = oneMonthLater, isEnabled = true
            ),
            // Các voucher không hợp lệ (hết hạn / chưa bắt đầu / hết lượt / đã tắt)
            Voucher(
                voucherId = "vc_expired2025", code = "EXPIRED2025", name = "Khuyến mãi đã hết hạn",
                discountType = "FIXED", discountValue = 500_000.0, minOrderValue = 1_000_000.0,
                usageLimit = 100, usedCount = 88, startAt = oneMonthAgo, endAt = yesterday, isEnabled = true
            ),
            Voucher(
                voucherId = "vc_newyear2027", code = "NEWYEAR2027", name = "Năm Mới 2027",
                discountType = "FIXED", discountValue = 300_000.0, minOrderValue = 2_000_000.0,
                usageLimit = 100, usedCount = 0, startAt = oneMonthLater, endAt = twoMonthsLater, isEnabled = true
            ),
            Voucher(
                voucherId = "vc_soldout99", code = "SOLDOUT99", name = "Flash Sale 100K",
                discountType = "FIXED", discountValue = 100_000.0, minOrderValue = 500_000.0,
                usageLimit = 50, usedCount = 50, startAt = oneMonthAgo, endAt = oneMonthLater, isEnabled = true
            ),
            Voucher(
                voucherId = "vc_voucher_tat", code = "VOUCHER_TAT", name = "Voucher đã tắt",
                discountType = "FIXED", discountValue = 50_000.0, minOrderValue = 100_000.0,
                usageLimit = 100, usedCount = 0, startAt = oneMonthAgo, endAt = oneMonthLater, isEnabled = false
            )
        )

        catalog = listOf(
            // 1. Nike Pegasus 41
            ProductWithVariants(
                Product(
                    productId = "nike_pegasus_41_fd2722_102", name = "Nike Pegasus 41",
                    brandId = "nike", categoryId = "running",
                    description = "Giày chạy bộ đường nhựa huyền thoại, trang bị đệm bọt ReactX cải tiến cùng bộ đôi đệm Air Zoom ở mũi và gót chân.",
                    basePrice = 3_829_000.0, salePrice = 3_200_000.0,
                    purpose = "Chạy bộ hàng ngày, luyện tập cự ly 5km - 21km",
                    material = "Engineered Mesh thoáng khí", cushioning = "ReactX Foam + Dual Air Zoom",
                    rating = 4.8, reviewCount = 142, totalSoldCount = 310, totalStockQuantity = 24,
                    status = "ACTIVE", createdAt = now, updatedAt = now
                ),
                listOf(
                    Variant(variantId = "peg41_white_40", color = "Trắng Bạc", size = "40", price = 3_200_000.0, stock = 6, status = "ACTIVE"),
                    Variant(variantId = "peg41_white_41", color = "Trắng Bạc", size = "41", price = 3_200_000.0, stock = 11, status = "ACTIVE"),
                    Variant(variantId = "peg41_white_42", color = "Trắng Bạc", size = "42", price = 3_200_000.0, stock = 5, status = "ACTIVE"),
                    Variant(variantId = "peg41_black_41", color = "Đen Trắng", size = "41", price = 3_200_000.0, stock = 2, status = "ACTIVE")
                )
            ),
            // 2. Nike Air Max 270
            ProductWithVariants(
                Product(
                    productId = "nike_air_max_270_ah8050", name = "Nike Air Max 270",
                    brandId = "nike", categoryId = "lifestyle",
                    description = "Mẫu sneaker thời trang với túi đệm Max Air cao 32mm ở gót chân êm ái bồng bềnh suốt cả ngày.",
                    basePrice = 4_490_000.0, salePrice = 3_590_000.0,
                    purpose = "Đi chơi, dạo phố, phong cách sneakerhead năng động",
                    material = "Vải dệt Knit co giãn", cushioning = "Túi khí Max Air 270 độ siêu nảy",
                    rating = 4.7, reviewCount = 198, totalSoldCount = 450, totalStockQuantity = 29,
                    status = "ACTIVE", createdAt = now, updatedAt = now
                ),
                listOf(
                    Variant(variantId = "am270_black_40", color = "Đen Đỏ", size = "40", price = 3_590_000.0, stock = 8, status = "ACTIVE"),
                    Variant(variantId = "am270_black_41", color = "Đen Đỏ", size = "41", price = 3_590_000.0, stock = 12, status = "ACTIVE"),
                    Variant(variantId = "am270_black_42", color = "Đen Đỏ", size = "42", price = 3_590_000.0, stock = 4, status = "ACTIVE"),
                    Variant(variantId = "am270_white_41", color = "Trắng Tinh", size = "41", price = 3_590_000.0, stock = 5, status = "ACTIVE")
                )
            ),
            // 3. Nike G.T. Cut 3
            ProductWithVariants(
                Product(
                    productId = "nike_gt_cut_3_dv2913", name = "Nike G.T. Cut 3",
                    brandId = "nike", categoryId = "basketball",
                    description = "Đôi giày bóng rổ đầu tiên được trang bị bọt ZoomX cao cấp nhất của Nike, bứt tốc thần tốc.",
                    basePrice = 5_290_000.0, salePrice = 4_490_000.0,
                    purpose = "Bóng rổ chuyên nghiệp, bứt tốc và cắt hướng đột ngột",
                    material = "Lưới kỹ thuật gia cường Flywire", cushioning = "Bọt ZoomX toàn bàn chân",
                    rating = 4.9, reviewCount = 88, totalSoldCount = 180, totalStockQuantity = 22,
                    status = "ACTIVE", createdAt = now, updatedAt = now
                ),
                listOf(
                    Variant(variantId = "gtcut3_white_41", color = "Trắng Xanh", size = "41", price = 4_490_000.0, stock = 7, status = "ACTIVE"),
                    Variant(variantId = "gtcut3_white_42", color = "Trắng Xanh", size = "42", price = 4_490_000.0, stock = 10, status = "ACTIVE"),
                    Variant(variantId = "gtcut3_white_43", color = "Trắng Xanh", size = "43", price = 4_490_000.0, stock = 5, status = "ACTIVE")
                )
            ),
            // 4. Giày Ultraboost 5 (có tiền tố "Giày " từng gây lỗi stop-word!)
            ProductWithVariants(
                Product(
                    productId = "adidas_ultraboost_5_white", name = "Giày Ultraboost 5",
                    brandId = "adidas", categoryId = "running",
                    description = "Giày chạy bộ đỉnh cao với công nghệ đệm Light BOOST V2 nhẹ hơn 30%, khung Torsion System chống vặn xoắn.",
                    basePrice = 4_900_000.0, salePrice = 2_450_000.0,
                    purpose = "Chạy bộ êm ái, bảo vệ khớp gối, đi bộ đường dài",
                    material = "Primeknit dệt kim ôm chân", cushioning = "Light BOOST V2 hoàn trả năng lượng",
                    rating = 4.7, reviewCount = 615, totalSoldCount = 1500, totalStockQuantity = 36,
                    status = "ACTIVE", createdAt = now, updatedAt = now
                ),
                listOf(
                    Variant(variantId = "ub5_white_40", color = "Trắng/Hồng", size = "40", price = 2_450_000.0, stock = 15, status = "ACTIVE"),
                    Variant(variantId = "ub5_white_41", color = "Trắng/Hồng", size = "41", price = 2_450_000.0, stock = 1, status = "ACTIVE"),
                    Variant(variantId = "ub5_white_42", color = "Trắng/Hồng", size = "42", price = 2_450_000.0, stock = 0, status = "OUT_OF_STOCK"),
                    Variant(variantId = "ub5_grey_40", color = "Xám Bạc", size = "40", price = 2_450_000.0, stock = 20, status = "ACTIVE")
                )
            ),
            // 5. Adidas Samba OG
            ProductWithVariants(
                Product(
                    productId = "adidas_samba_og_b75806", name = "Adidas Samba OG",
                    brandId = "adidas", categoryId = "lifestyle",
                    description = "Đôi sneaker biểu tượng vượt thời gian sở hữu chất liệu da cao cấp và mũi da lộn chữ T kinh điển.",
                    basePrice = 2_700_000.0, salePrice = null,
                    purpose = "Sneaker cổ điển vintage, đi học, đi làm, phối đồ casual",
                    material = "Da hạt cao cấp + Mũi da lộn chữ T", cushioning = "Đế cao su gum truyền thống",
                    rating = 4.8, reviewCount = 890, totalSoldCount = 2200, totalStockQuantity = 40,
                    status = "ACTIVE", createdAt = now, updatedAt = now
                ),
                listOf(
                    Variant(variantId = "samba_white_39", color = "Trắng Đen", size = "39", price = 2_700_000.0, stock = 6, status = "ACTIVE"),
                    Variant(variantId = "samba_white_40", color = "Trắng Đen", size = "40", price = 2_700_000.0, stock = 12, status = "ACTIVE"),
                    Variant(variantId = "samba_white_41", color = "Trắng Đen", size = "41", price = 2_700_000.0, stock = 15, status = "ACTIVE"),
                    Variant(variantId = "samba_white_42", color = "Trắng Đen", size = "42", price = 2_700_000.0, stock = 7, status = "ACTIVE")
                )
            ),
            // 6. Adidas Supernova Rise
            ProductWithVariants(
                Product(
                    productId = "adidas_supernova_rise_ig5840", name = "Adidas Supernova Rise",
                    brandId = "adidas", categoryId = "running",
                    description = "Mẫu giày chạy bộ phục hồi sử dụng đệm Dreamstrike+ mật độ sinh học cao mang đến những bước chạy êm ái.",
                    basePrice = 3_800_000.0, salePrice = 2_990_000.0,
                    purpose = "Chạy bộ phục hồi, tập luyện hàng ngày êm ái",
                    material = "Sandwich Mesh đa lớp", cushioning = "Bọt Dreamstrike+ mật độ cao",
                    rating = 4.6, reviewCount = 95, totalSoldCount = 210, totalStockQuantity = 19,
                    status = "ACTIVE", createdAt = now, updatedAt = now
                ),
                listOf(
                    Variant(variantId = "supernova_blue_40", color = "Xanh Dạ Quang", size = "40", price = 2_990_000.0, stock = 6, status = "ACTIVE"),
                    Variant(variantId = "supernova_blue_41", color = "Xanh Dạ Quang", size = "41", price = 2_990_000.0, stock = 9, status = "ACTIVE"),
                    Variant(variantId = "supernova_blue_42", color = "Xanh Dạ Quang", size = "42", price = 2_990_000.0, stock = 4, status = "ACTIVE")
                )
            ),
            // 7. ASICS Gel-Nimbus 26
            ProductWithVariants(
                Product(
                    productId = "asics_gel_nimbus_26_1011b794", name = "ASICS Gel-Nimbus 26",
                    brandId = "asics", categoryId = "running",
                    description = "Được mệnh danh là 'đôi giày chạy êm nhất hành tinh', tích hợp công nghệ PureGEL mềm hơn 65% cùng bọt FF BLAST PLUS ECO.",
                    basePrice = 4_290_000.0, salePrice = 3_690_000.0,
                    purpose = "Chạy marathon, chạy cự ly dài 21km - 42km, tiếp đất siêu êm",
                    material = "Knit dệt co giãn cao cấp", cushioning = "PureGEL + Bọt FF BLAST PLUS ECO",
                    rating = 4.9, reviewCount = 160, totalSoldCount = 340, totalStockQuantity = 26,
                    status = "ACTIVE", createdAt = now, updatedAt = now
                ),
                listOf(
                    Variant(variantId = "nimbus26_blue_40", color = "Xanh Navy", size = "40", price = 3_690_000.0, stock = 7, status = "ACTIVE"),
                    Variant(variantId = "nimbus26_blue_41", color = "Xanh Navy", size = "41", price = 3_690_000.0, stock = 11, status = "ACTIVE"),
                    Variant(variantId = "nimbus26_blue_42", color = "Xanh Navy", size = "42", price = 3_690_000.0, stock = 5, status = "ACTIVE"),
                    Variant(variantId = "nimbus26_blue_43", color = "Xanh Navy", size = "43", price = 3_690_000.0, stock = 3, status = "ACTIVE")
                )
            ),
            // 8. ASICS Gel-Kayano 30
            ProductWithVariants(
                Product(
                    productId = "asics_gel_kayano_30_1011b548", name = "ASICS Gel-Kayano 30",
                    brandId = "asics", categoryId = "running",
                    description = "Dòng giày chạy chuyên hỗ trợ kiểm soát chuyển động tốt nhất của ASICS, giải cứu bàn chân bẹt nhờ cấu trúc ổn định sinh học 4D GUIDANCE SYSTEM.",
                    basePrice = 4_490_000.0, salePrice = 3_890_000.0,
                    purpose = "Chạy bộ cho người chân bẹt, hỗ trợ chống sụp vòm cổ chân",
                    material = "Engineered Stretch Mesh", cushioning = "4D GUIDANCE SYSTEM + PureGEL",
                    rating = 4.8, reviewCount = 120, totalSoldCount = 280, totalStockQuantity = 21,
                    status = "ACTIVE", createdAt = now, updatedAt = now
                ),
                listOf(
                    Variant(variantId = "kayano30_black_40", color = "Đen Bạc", size = "40", price = 3_890_000.0, stock = 5, status = "ACTIVE"),
                    Variant(variantId = "kayano30_black_41", color = "Đen Bạc", size = "41", price = 3_890_000.0, stock = 10, status = "ACTIVE"),
                    Variant(variantId = "kayano30_black_42", color = "Đen Bạc", size = "42", price = 3_890_000.0, stock = 6, status = "ACTIVE")
                )
            ),
            // 9. New Balance 574 Core
            ProductWithVariants(
                Product(
                    productId = "nb_574_core_ml574evw", name = "New Balance 574 Core",
                    brandId = "newbalance", categoryId = "lifestyle",
                    description = "Thiết kế giày sneaker di sản đại diện cho phong cách tối giản thanh lịch của New Balance, kết hợp đệm bọt EVA cùng vành bảo vệ gót ENCAP.",
                    basePrice = 2_395_000.0, salePrice = 1_890_000.0,
                    purpose = "Sneaker cổ điển biểu tượng của New Balance, đi học, đi chơi",
                    material = "Da lộn Suede + Lưới dệt Mesh", cushioning = "Viền ENCAP bền bỉ + Đệm EVA",
                    rating = 4.7, reviewCount = 520, totalSoldCount = 1800, totalStockQuantity = 37,
                    status = "ACTIVE", createdAt = now, updatedAt = now
                ),
                listOf(
                    Variant(variantId = "nb574_grey_40", color = "Xám Cổ Điển", size = "40", price = 1_890_000.0, stock = 8, status = "ACTIVE"),
                    Variant(variantId = "nb574_grey_41", color = "Xám Cổ Điển", size = "41", price = 1_890_000.0, stock = 16, status = "ACTIVE"),
                    Variant(variantId = "nb574_grey_42", color = "Xám Cổ Điển", size = "42", price = 1_890_000.0, stock = 7, status = "ACTIVE"),
                    Variant(variantId = "nb574_navy_41", color = "Xanh Navy", size = "41", price = 1_890_000.0, stock = 6, status = "ACTIVE")
                )
            ),
            // 10. New Balance Fresh Foam X 1080v13
            ProductWithVariants(
                Product(
                    productId = "nb_fresh_foam_x_1080_v13", name = "New Balance Fresh Foam X 1080v13",
                    brandId = "newbalance", categoryId = "running",
                    description = "Mẫu giày chạy bộ êm ái hàng đầu từ New Balance, sở hữu lớp đệm Fresh Foam X bồng bềnh dày dặn.",
                    basePrice = 4_195_000.0, salePrice = 3_490_000.0,
                    purpose = "Chạy bộ êm ái, bồng bềnh, hỗ trợ phục hồi sau thi đấu",
                    material = "Engineered Air Mesh siêu nhẹ", cushioning = "Fresh Foam X bồng bềnh như mây",
                    rating = 4.8, reviewCount = 145, totalSoldCount = 310, totalStockQuantity = 21,
                    status = "ACTIVE", createdAt = now, updatedAt = now
                ),
                listOf(
                    Variant(variantId = "nb1080_white_40", color = "Trắng Xanh", size = "40", price = 3_490_000.0, stock = 6, status = "ACTIVE"),
                    Variant(variantId = "nb1080_white_41", color = "Trắng Xanh", size = "41", price = 3_490_000.0, stock = 10, status = "ACTIVE"),
                    Variant(variantId = "nb1080_white_42", color = "Trắng Xanh", size = "42", price = 3_490_000.0, stock = 5, status = "ACTIVE")
                )
            ),
            // 11. Converse Chuck 70 Vintage Canvas
            ProductWithVariants(
                Product(
                    productId = "converse_chuck_70_vintage_162058c", name = "Converse Chuck 70 Vintage Canvas",
                    brandId = "converse", categoryId = "lifestyle",
                    description = "Phiên bản nâng cấp cao cấp của đôi Chuck Taylor nguyên bản thập niên 70, vải canvas 12oz siêu dày dặn và lót OrthoLite.",
                    basePrice = 2_100_000.0, salePrice = 1_690_000.0,
                    purpose = "Học sinh, sinh viên, phối đồ retro, thời trang bất hủ",
                    material = "Vải Canvas 12oz dày dặn", cushioning = "Lót giày đệm OrthoLite êm ái",
                    rating = 4.8, reviewCount = 1200, totalSoldCount = 3500, totalStockQuantity = 44,
                    status = "ACTIVE", createdAt = now, updatedAt = now
                ),
                listOf(
                    Variant(variantId = "c70_black_39", color = "Đen Cổ Cao", size = "39", price = 1_690_000.0, stock = 10, status = "ACTIVE"),
                    Variant(variantId = "c70_black_40", color = "Đen Cổ Cao", size = "40", price = 1_690_000.0, stock = 14, status = "ACTIVE"),
                    Variant(variantId = "c70_black_41", color = "Đen Cổ Cao", size = "41", price = 1_690_000.0, stock = 15, status = "ACTIVE"),
                    Variant(variantId = "c70_black_42", color = "Đen Cổ Cao", size = "42", price = 1_690_000.0, stock = 5, status = "ACTIVE")
                )
            ),
            // 12. Puma RS-X Efekt PRM
            ProductWithVariants(
                Product(
                    productId = "puma_rs_x_efekt_390776", name = "Puma RS-X Efekt PRM",
                    brandId = "puma", categoryId = "lifestyle",
                    description = "Phong cách thiết kế vị lai ấn tượng tôn vinh công nghệ giảm chấn Running System (RS) kinh điển của Puma.",
                    basePrice = 3_299_000.0, salePrice = 2_290_000.0,
                    purpose = "Sneaker chunky cá tính, dạo phố, phong cách Y2K nổi bật",
                    material = "Lưới Mesh + Da nubuck cao cấp", cushioning = "Running System (RS) đệm êm giảm chấn",
                    rating = 4.6, reviewCount = 130, totalSoldCount = 410, totalStockQuantity = 25,
                    status = "ACTIVE", createdAt = now, updatedAt = now
                ),
                listOf(
                    Variant(variantId = "rsx_white_39", color = "Trắng Xám", size = "39", price = 2_290_000.0, stock = 5, status = "ACTIVE"),
                    Variant(variantId = "rsx_white_40", color = "Trắng Xám", size = "40", price = 2_290_000.0, stock = 8, status = "ACTIVE"),
                    Variant(variantId = "rsx_white_41", color = "Trắng Xám", size = "41", price = 2_290_000.0, stock = 9, status = "ACTIVE"),
                    Variant(variantId = "rsx_white_42", color = "Trắng Xám", size = "42", price = 2_290_000.0, stock = 3, status = "ACTIVE")
                )
            ),
            // 13. Puma Deviate Nitro 2
            ProductWithVariants(
                Product(
                    productId = "puma_deviate_nitro_2_376807", name = "Puma Deviate Nitro 2",
                    brandId = "puma", categoryId = "running",
                    description = "Vũ khí chạy marathon cự ly dài tối ưu tốc độ đỉnh cao với tấm đĩa carbon INNOPLATE và đệm NITRO Elite.",
                    basePrice = 4_199_000.0, salePrice = 2_990_000.0,
                    purpose = "Chạy đua marathon cự ly 10k-42k, trợ lực bật nảy tốc độ cao",
                    material = "Lưới Mesh kỹ thuật siêu thoáng khí", cushioning = "NITRO Elite Foam + Tấm carbon INNOPLATE",
                    rating = 4.8, reviewCount = 110, totalSoldCount = 250, totalStockQuantity = 17,
                    status = "ACTIVE", createdAt = now, updatedAt = now
                ),
                listOf(
                    Variant(variantId = "deviate_orange_40", color = "Cam Lửa", size = "40", price = 2_990_000.0, stock = 5, status = "ACTIVE"),
                    Variant(variantId = "deviate_orange_41", color = "Cam Lửa", size = "41", price = 2_990_000.0, stock = 8, status = "ACTIVE"),
                    Variant(variantId = "deviate_orange_42", color = "Cam Lửa", size = "42", price = 2_990_000.0, stock = 4, status = "ACTIVE")
                )
            )
        )

        validProductIds = catalog.map { it.product.productId }.toSet()
    }

    private fun ask(
        text: String,
        recent: List<Message> = emptyList(),
        pinnedId: String? = null,
        pinnedName: String? = null,
        pinnedColor: String? = null,
        pinnedSize: String? = null,
        customCatalog: List<ProductWithVariants> = catalog
    ): CatalogAnalysisResult {
        val msg = Message(
            messageId = "u_1",
            senderType = "USER",
            content = text,
            productId = pinnedId,
            productName = pinnedName,
            productColor = pinnedColor,
            productSize = pinnedSize
        )
        val res = CatalogQueryAnalyzer.analyze(
            userMessage = msg,
            catalog = customCatalog,
            vouchers = vouchers,
            brands = brands,
            categories = categories,
            recentMessages = recent
        )
        assertNoHallucinatedProducts(res, customCatalog)
        return res
    }

    private fun assertNoHallucinatedProducts(
        result: CatalogAnalysisResult,
        targetCatalog: List<ProductWithVariants>
    ) {
        val activeIds = targetCatalog.filter { it.product.status != "DISABLED" }.map { it.product.productId }.toSet()
        assertTrue("Reply không được để trống", result.reply.isNotBlank())
        assertEquals(
            "Không được trùng lặp productId trong recommendations",
            result.recommendedProductIds.size,
            result.recommendedProductIds.distinct().size
        )
        result.recommendedProductIds.forEach { id ->
            assertTrue("Phát hiện ID ảo hoặc đã ngừng kinh doanh: $id", id in activeIds)
        }
    }

    // =========================================================================
    // NHÓM 1: KHẮC PHỤC LỖI STOP-WORD "GIÀY" & DANH MỤC RỘNG (TESTS 1 - 5)
    // =========================================================================

    @Test
    fun test01_broadRunningQuery_returnsMultipleDistinctRunningShoesNotJustUltraboost() {
        val res = ask("Các mẫu giày chạy bộ phù hợp")
        assertTrue(
            "Phải gợi ý ít nhất 3 mẫu giày chạy bộ khác nhau (thực tế=${res.recommendedProductIds.size}: ${res.recommendedProductIds})",
            res.recommendedProductIds.size >= 3
        )
        val runningIds = catalog.filter { it.product.categoryId == "running" }.map { it.product.productId }.toSet()
        assertTrue("Mọi mẫu gợi ý phải thuộc danh mục running", res.recommendedProductIds.all { it in runningIds })
        assertTrue(
            "Không được chỉ trả về duy nhất Giày Ultraboost 5",
            res.recommendedProductIds.any { it != "adidas_ultraboost_5_white" }
        )
        assertTrue("Phải nhắc tới tổng 7 mẫu giày chạy bộ", res.reply.contains("7 mẫu"))
    }

    @Test
    fun test02_stopWordRegression_genericWordsNeverFalseMatchUltraboost5() {
        val mentioned = CatalogQueryAnalyzer.findMentionedProducts(
            "Tư vấn các mẫu giày thể thao chính hãng phù hợp đi học",
            catalog
        )
        assertTrue("Câu hỏi chung chứa từ 'giày' không được khớp nhầm tên riêng sản phẩm", mentioned.isEmpty())
    }

    @Test
    fun test03_lifestyleQuery_returnsMultipleLifestyleSneakers() {
        val res = ask("Tư vấn giày đi học đi chơi thời trang")
        assertTrue("Phải gợi ý ít nhất 3 mẫu lifestyle", res.recommendedProductIds.size >= 3)
        val lifestyleIds = catalog.filter { it.product.categoryId == "lifestyle" }.map { it.product.productId }.toSet()
        assertTrue(res.recommendedProductIds.all { it in lifestyleIds })
    }

    @Test
    fun test04_basketballQuery_returnsNikeGtCut3Accurately() {
        val res = ask("Shop có mẫu giày bóng rổ nào bật nảy bám sân tốt không?")
        assertEquals(listOf("nike_gt_cut_3_dv2913"), res.recommendedProductIds)
        assertTrue(res.reply.contains("Nike G.T. Cut 3"))
        assertTrue(res.reply.contains("4.490.000đ"))
    }

    @Test
    fun test05_gymTrainingQuery_recommendsSuitableStableAndCardioShoes() {
        val res = ask("Tư vấn giúp mình giày tập gym ổn định")
        assertTrue("Phải gợi ý các mẫu phù hợp tập tạ/cardio phòng gym", res.recommendedProductIds.isNotEmpty())
        assertTrue(res.reply.lowercase().contains("gym"))
    }

    // =========================================================================
    // NHÓM 2: LỌC ĐA TIÊU CHÍ KẾT HỢP (MULTI-FACET) & CHUYÊN SÂU (TESTS 6 - 11)
    // =========================================================================

    @Test
    fun test06_multiFacet_nikeRunningUnder3_5MillionSize41_returnsOnlyPegasus41() {
        val res = ask("Tìm giày chạy bộ Nike dưới 3.5 triệu size 41")
        assertEquals(listOf("nike_pegasus_41_fd2722_102"), res.recommendedProductIds)
        assertTrue(res.reply.contains("Nike Pegasus 41"))
        assertTrue(res.reply.contains("3.200.000đ"))
        assertTrue(res.reply.contains("41"))
    }

    @Test
    fun test07_flatFootRunningQuery_prioritizesAsicsGelKayano30First() {
        val res = ask("Tư vấn giày chạy cho người chân bẹt chống lật cổ chân")
        assertTrue(res.recommendedProductIds.isNotEmpty())
        assertEquals("ASICS Gel-Kayano 30 phải đứng vị trí số 1 cho người chân bẹt", "asics_gel_kayano_30_1011b548", res.recommendedProductIds.first())
        assertTrue(res.reply.contains("ASICS Gel-Kayano 30"))
        assertTrue(res.reply.contains("3.890.000đ"))
    }

    @Test
    fun test08_multiFacet_runningStrictlyUnder3Million_excludes3_2MillionPegasus() {
        val res = ask("Giày chạy bộ dưới 3 triệu")
        assertEquals(
            setOf("adidas_ultraboost_5_white", "adidas_supernova_rise_ig5840", "puma_deviate_nitro_2_376807"),
            res.recommendedProductIds.toSet()
        )
        assertFalse("Pegasus 41 giá 3.200.000đ không được lọt vào lọc 'dưới 3 triệu'", "nike_pegasus_41_fd2722_102" in res.recommendedProductIds)
    }

    @Test
    fun test09_multiFacet_newBalanceAliasNb_returnsBothNbModels() {
        val res = ask("Xem các mẫu giày NB đang có tại shop")
        assertEquals(
            setOf("nb_574_core_ml574evw", "nb_fresh_foam_x_1080_v13"),
            res.recommendedProductIds.toSet()
        )
    }

    @Test
    fun test10_multiFacet_budgetRangeFrom2To3MillionLifestyle() {
        val res = ask("Giày đi chơi từ 2 triệu đến 3 triệu size 40")
        assertEquals(
            setOf("adidas_samba_og_b75806", "puma_rs_x_efekt_390776"),
            res.recommendedProductIds.toSet()
        )
    }

    @Test
    fun test11_diacriticInsensitiveQuery_handlesUnaccentedVietnameseProperly() {
        val res = ask("tu van giay chay bo cho nguoi chan bet")
        assertTrue(res.recommendedProductIds.isNotEmpty())
        assertEquals("asics_gel_kayano_30_1011b548", res.recommendedProductIds.first())
    }

    // =========================================================================
    // NHÓM 3: SO SÁNH ĐỘNG BẤT KỲ 2-3 ĐÔI GIÀY NÀO (TESTS 12 - 14)
    // =========================================================================

    @Test
    fun test12_dynamicComparison_gelNimbus26VsGelKayano30() {
        val res = ask("So sánh Gel-Nimbus 26 và Gel-Kayano 30")
        assertEquals(
            listOf("asics_gel_nimbus_26_1011b794", "asics_gel_kayano_30_1011b548"),
            res.recommendedProductIds
        )
        assertTrue(res.reply.contains("ASICS Gel-Nimbus 26"))
        assertTrue(res.reply.contains("ASICS Gel-Kayano 30"))
        assertTrue(res.reply.contains("3.690.000đ"))
        assertTrue(res.reply.contains("3.890.000đ"))
        assertTrue("Phải tính đúng mức chênh lệch 200.000đ", res.reply.contains("200.000đ"))
        assertFalse("Tuyệt đối không được hardcode Ultraboost 5 khi khách hỏi ASICS", res.reply.contains("Ultraboost 5"))
    }

    @Test
    fun test13_dynamicComparison_sambaOgVsChuck70() {
        val res = ask("So sánh Samba OG và Chuck 70")
        assertEquals(
            listOf("adidas_samba_og_b75806", "converse_chuck_70_vintage_162058c"),
            res.recommendedProductIds
        )
        assertTrue(res.reply.contains("Adidas Samba OG"))
        assertTrue(res.reply.contains("Converse Chuck 70 Vintage Canvas"))
        assertTrue(res.reply.contains("2.700.000đ"))
        assertTrue(res.reply.contains("1.690.000đ"))
        assertTrue("Phải nêu chênh lệch giá 1.010.000đ", res.reply.contains("1.010.000đ"))
    }

    @Test
    fun test14_dynamicComparison_threeRunningModelsSimultaneously() {
        val res = ask("So sánh Pegasus 41, Deviate Nitro 2 và Ultraboost 5")
        assertEquals(
            listOf("nike_pegasus_41_fd2722_102", "puma_deviate_nitro_2_376807", "adidas_ultraboost_5_white"),
            res.recommendedProductIds
        )
        assertTrue(res.reply.contains("NITRO Elite"))
        assertTrue(res.reply.contains("ReactX"))
        assertTrue(res.reply.contains("Light BOOST V2"))
    }

    // =========================================================================
    // NHÓM 4: QUY ĐỔI CHIỀU DÀI BÀN CHÂN CM -> SIZE EU 36..45 & CHÂN BÈ (TESTS 15 - 20)
    // =========================================================================

    @Test
    fun test15_footLength23_5cm_mapsToSize38AndRelaxesToNeighborSize39() {
        val res = ask("Chân mình dài 23.5cm thì mang size mấy?")
        assertTrue("23.5cm phải quy đổi ra Size 38 EU", res.reply.contains("Size 38 EU"))
        assertTrue("Khi kho hết Size 38, phải gợi ý size kế cận Size 39", res.reply.contains("Size 39"))
        val size39Ids = setOf("adidas_samba_og_b75806", "converse_chuck_70_vintage_162058c", "puma_rs_x_efekt_390776")
        assertTrue(res.recommendedProductIds.isNotEmpty() && res.recommendedProductIds.all { it in size39Ids })
    }

    @Test
    fun test16_footLength24_5cm_mapsToSize39AndReturnsInStockSize39Models() {
        val res = ask("Chân dài 24.5cm đi giày size gì?")
        assertTrue("24.5cm phải quy đổi chuẩn Size 39 EU", res.reply.contains("Size 39 EU"))
        assertEquals(
            setOf("adidas_samba_og_b75806", "converse_chuck_70_vintage_162058c", "puma_rs_x_efekt_390776"),
            res.recommendedProductIds.toSet()
        )
    }

    @Test
    fun test17_footLength25_5cmWideFoot_upsizesFrom41To42AndExcludesOutOfStockSize42() {
        val res = ask("Chân dài 25.5cm nhưng bàn chân bè ngang thì chọn size mấy?")
        assertTrue("Phải nhắc cỡ chuẩn 41 EU", res.reply.contains("Size 41 EU"))
        assertTrue("Chân bè phải khuyên tăng lên Size 42 EU", res.reply.contains("Size 42 EU"))
        assertFalse(
            "Ultraboost 5 có Size 42 stock=0 (OUT_OF_STOCK) nên không được gợi ý là sẵn Size 42",
            "adidas_ultraboost_5_white" in res.recommendedProductIds
        )
        assertTrue("Các mẫu gợi ý đều phải thực sự còn hàng Size 42", res.recommendedProductIds.all { id ->
            val item = catalog.first { it.product.productId == id }
            item.variants.any { v -> v.size == "42" && v.stock > 0 && v.status == "ACTIVE" }
        })
    }

    @Test
    fun test18_footLength27cm_mapsToSize43AndReturnsNimbus26AndGtCut3() {
        val res = ask("Chân dài 27cm mang size mấy và shop còn đôi nào?")
        assertTrue("27cm phải quy đổi chuẩn Size 43 EU", res.reply.contains("Size 43 EU"))
        assertEquals(
            setOf("asics_gel_nimbus_26_1011b794", "nike_gt_cut_3_dv2913"),
            res.recommendedProductIds.toSet()
        )
    }

    @Test
    fun test19_outOfStockSize44_triggersSizeRelaxationToSize43() {
        val res = ask("Shop có đôi giày nào còn size 44 không?")
        assertTrue(res.reply.contains("tạm hết Size 44"))
        assertTrue("Phải gợi ý size lân cận gần nhất là Size 43", res.reply.contains("Size 43"))
        assertEquals(
            setOf("asics_gel_nimbus_26_1011b794", "nike_gt_cut_3_dv2913"),
            res.recommendedProductIds.toSet()
        )
    }

    @Test
    fun test20_fullEuSizeChart36To45AndNarrowFootCoverage() {
        assertEquals("36", CatalogQueryAnalyzer.adviseFootSize(22.4).standardEuSize)
        assertEquals("37", CatalogQueryAnalyzer.adviseFootSize(23.0).standardEuSize)
        assertEquals("38", CatalogQueryAnalyzer.adviseFootSize(23.5).standardEuSize)
        assertEquals("39", CatalogQueryAnalyzer.adviseFootSize(24.5).standardEuSize)
        assertEquals("40", CatalogQueryAnalyzer.adviseFootSize(25.0).standardEuSize)
        assertEquals("41", CatalogQueryAnalyzer.adviseFootSize(25.5).standardEuSize)
        assertEquals("42", CatalogQueryAnalyzer.adviseFootSize(26.3).standardEuSize)
        assertEquals("43", CatalogQueryAnalyzer.adviseFootSize(27.0).standardEuSize)
        assertEquals("44", CatalogQueryAnalyzer.adviseFootSize(27.5).standardEuSize)
        assertEquals("45", CatalogQueryAnalyzer.adviseFootSize(28.3).standardEuSize)

        val narrowAdvice = CatalogQueryAnalyzer.adviseFootSize(25.0, isNarrowFoot = true)
        assertEquals("40", narrowAdvice.recommendedEuSize)
        assertTrue(narrowAdvice.guidanceText.contains("heel-lock"))
    }

    // =========================================================================
    // NHÓM 5: NỚI LỎNG ĐIỀU KIỆN NGÂN SÁCH & ĐA TIÊU CHÍ (TESTS 21 - 22)
    // =========================================================================

    @Test
    fun test21_budgetBelowMinimumStorePrice_explainsMinPriceAndSuggestsRelaxation() {
        val res = ask("Tìm giày thể thao dưới 1 triệu")
        assertTrue("Phải báo giá thấp nhất cửa hàng là 1.690.000đ", res.reply.contains("1.690.000đ"))
        assertTrue("Phải nhắc tới Converse Chuck 70 Vintage Canvas", res.reply.contains("Converse Chuck 70"))
        assertTrue("Phải nêu rõ thứ tự nới lỏng ưu tiên", res.reply.contains("(1) Giá -> (2) Màu sắc -> (3) Thương hiệu -> (4) Mục đích sử dụng"))
        assertEquals("converse_chuck_70_vintage_162058c", res.recommendedProductIds.first())
    }

    @Test
    fun test22_multiFacetNoMatch_nikeRunningUnder2_5Million_relaxesPriceWithVoucherTip() {
        val res = ask("Giày chạy bộ Nike dưới 2.5 triệu")
        assertTrue(res.reply.contains("Nike Pegasus 41"))
        assertTrue(res.reply.contains("3.200.000đ"))
        assertTrue("Phải gợi ý mã giảm giá RUNNING15 cho giày chạy bộ", res.reply.contains("RUNNING15"))
        assertEquals("nike_pegasus_41_fd2722_102", res.recommendedProductIds.first())
    }

    // =========================================================================
    // NHÓM 6: LIVE VOUCHERS & CHÍNH SÁCH ĐỔI TRẢ / VIETQR / SHIP (TESTS 23 - 27)
    // =========================================================================

    @Test
    fun test23_liveVoucherQuery_listsOnlyActiveVouchersAndExcludesExpiredDisabledExhausted() {
        val res = ask("Shop hiện đang có những mã giảm giá voucher nào?")
        assertTrue(res.reply.contains("SOLE200"))
        assertTrue(res.reply.contains("SOLE10"))
        assertTrue(res.reply.contains("FREESHIP"))
        assertTrue(res.reply.contains("RUNNING15"))
        assertTrue(res.reply.contains("WELCOME50"))
        // Không được gợi ý các mã hết hạn / chưa bắt đầu / hết lượt / đã tắt
        assertFalse(res.reply.contains("EXPIRED2025"))
        assertFalse(res.reply.contains("NEWYEAR2027"))
        assertFalse(res.reply.contains("SOLDOUT99"))
        assertFalse(res.reply.contains("VOUCHER_TAT"))
    }

    @Test
    fun test24_specificExpiredVoucherInquiry_explainsWhyInvalidAndShowsActiveOnes() {
        val res = ask("Mã EXPIRED2025 còn dùng được không shop?")
        assertTrue(res.reply.contains("EXPIRED2025"))
        assertTrue(res.reply.contains("quá hạn"))
        assertTrue(res.reply.contains("SOLE200"))
    }

    @Test
    fun test25_exchangeAndReturnPolicyQuery_mentions7DayPolicyAndRefund() {
        val res = ask("Giày mua về mang không vừa có được đổi size hay trả hàng hoàn tiền không?")
        assertTrue("Phải nêu rõ thời hạn 7 ngày", res.reply.contains("7 ngày"))
        assertTrue(res.reply.lowercase().contains("đổi size"))
        assertTrue(res.reply.lowercase().contains("hoàn tiền"))
        assertTrue(res.recommendedProductIds.isEmpty())
    }

    @Test
    fun test26_vietQrAndPaymentPolicyQuery_mentions5MinuteStockHoldAndCod() {
        val res = ask("Thanh toán quét mã VietQR giữ hàng trong bao lâu, có COD không?")
        assertTrue("Phải nêu rõ giữ hàng 5 phút", res.reply.contains("5 phút"))
        assertTrue(res.reply.contains("COD"))
        assertTrue(res.reply.contains("VietQR"))
    }

    @Test
    fun test27_shippingFeePolicyQuery_mentions30kStandardAnd60kExpress() {
        val res = ask("Phí vận chuyển giao hàng tiêu chuẩn và hỏa tốc là bao nhiêu tiền?")
        assertTrue(res.reply.contains("30.000đ"))
        assertTrue(res.reply.contains("2 - 3 ngày"))
        assertTrue(res.reply.contains("60.000đ"))
        assertTrue(res.reply.contains("FREESHIP"))
    }

    // =========================================================================
    // NHÓM 7: NGỮ CẢNH GHIM SẢN PHẨM (PINNED PRODUCT CONTEXT) (TESTS 28 - 30)
    // =========================================================================

    @Test
    fun test28_pinnedProduct_inStockVariant_reportsExactStockAndPrice() {
        val res = ask(
            text = "Đôi này phiên bản mình đang chọn còn hàng không?",
            pinnedId = "nike_pegasus_41_fd2722_102",
            pinnedName = "Nike Pegasus 41",
            pinnedColor = "Trắng Bạc",
            pinnedSize = "41"
        )
        assertTrue(res.recommendedProductIds.contains("nike_pegasus_41_fd2722_102"))
        assertTrue(res.reply.contains("CÒN HÀNG (11 đôi)"))
        assertTrue(res.reply.contains("3.200.000đ"))
    }

    @Test
    fun test29_pinnedProduct_outOfStockVariant_warnsAndListsAvailableVariants() {
        val res = ask(
            text = "Kiểm tra giúp mình size này còn không",
            pinnedId = "adidas_ultraboost_5_white",
            pinnedName = "Giày Ultraboost 5",
            pinnedColor = "Trắng/Hồng",
            pinnedSize = "42"
        )
        assertTrue(res.reply.contains("ĐÃ HẾT HÀNG"))
        assertTrue("Phải liệt kê các size còn sẵn như Size 40, Size 41", res.reply.contains("Size 40") && res.reply.contains("Size 41"))
    }

    @Test
    fun test30_pinnedProduct_disabledProduct_warnsDiscontinuedAndNeverRecommendsDisabledId() {
        val disabledProd = catalog.first().product.copy(productId = "disabled_shoe_99", name = "Giày Cũ Ngừng Bán", status = "DISABLED")
        val customCatalog = catalog + ProductWithVariants(disabledProd, emptyList())
        val res = ask(
            text = "Đôi này còn mua được không shop?",
            pinnedId = "disabled_shoe_99",
            pinnedName = "Giày Cũ Ngừng Bán",
            customCatalog = customCatalog
        )
        assertTrue(res.reply.lowercase().contains("ngừng kinh doanh"))
        assertFalse("Tuyệt đối không trả về ID sản phẩm DISABLED", "disabled_shoe_99" in res.recommendedProductIds)
        assertTrue("Phải gợi ý sản phẩm thay thế đang hoạt động", res.recommendedProductIds.isNotEmpty())
    }

    // =========================================================================
    // NHÓM 8: HỘI THOẠI NHIỀU LƯỢT (MULTI-TURN FOLLOW-UPS) (TESTS 31 - 33)
    // =========================================================================

    @Test
    fun test31_multiTurnFollowUp_firstShoeSizeCheck() {
        val prevAi = Message(
            messageId = "ai_prev",
            senderType = "AI",
            content = "Mình gợi ý 2 mẫu ASICS nổi bật...",
            recommendedProductIds = listOf("asics_gel_nimbus_26_1011b794", "asics_gel_kayano_30_1011b548")
        )
        val res = ask("Đôi đầu tiên còn size 43 không?", recent = listOf(prevAi))
        assertEquals(listOf("asics_gel_nimbus_26_1011b794"), res.recommendedProductIds)
        assertTrue(res.reply.contains("ASICS Gel-Nimbus 26"))
        assertTrue(res.reply.contains("3 đôi"))
    }

    @Test
    fun test32_multiTurnFollowUp_compareTopTwoFromHistory() {
        val prevAi = Message(
            messageId = "ai_prev",
            senderType = "AI",
            content = "Hai mẫu sneaker cổ điển đáng mua...",
            recommendedProductIds = listOf("nb_574_core_ml574evw", "converse_chuck_70_vintage_162058c")
        )
        val res = ask("So sánh 2 đôi trên giúp mình", recent = listOf(prevAi))
        assertEquals(
            listOf("nb_574_core_ml574evw", "converse_chuck_70_vintage_162058c"),
            res.recommendedProductIds
        )
        assertTrue(res.reply.contains("New Balance 574 Core"))
        assertTrue(res.reply.contains("Converse Chuck 70 Vintage Canvas"))
    }

    @Test
    fun test33_multiTurnFollowUp_askOtherColorsOfPreviousProduct() {
        val prevAi = Message(
            messageId = "ai_prev",
            senderType = "AI",
            content = "Nike Pegasus 41 là mẫu chạy bộ hàng ngày rất tốt.",
            recommendedProductIds = listOf("nike_pegasus_41_fd2722_102")
        )
        val res = ask("Còn màu nào khác không?", recent = listOf(prevAi))
        assertEquals(listOf("nike_pegasus_41_fd2722_102"), res.recommendedProductIds)
        assertTrue(res.reply.contains("Trắng Bạc") && res.reply.contains("Đen Trắng"))
    }

    // =========================================================================
    // NHÓM 9: RẺ NHẤT / ĐẮT NHẤT / BÁN CHẠY / TỔNG QUAN 7 HÃNG / NGOÀI LỀ / HẬU KIỂM (TESTS 34 - 38)
    // =========================================================================

    @Test
    fun test34_superlatives_cheapestMostExpensiveAndBestSeller() {
        val cheapest = ask("Sản phẩm nào đang có giá rẻ nhất?")
        assertEquals("converse_chuck_70_vintage_162058c", cheapest.recommendedProductIds.first())
        assertTrue(cheapest.reply.contains("1.690.000đ"))

        val cheapestRunning = ask("Giày chạy bộ nào rẻ nhất?")
        assertEquals("adidas_ultraboost_5_white", cheapestRunning.recommendedProductIds.first())
        assertTrue(cheapestRunning.reply.contains("2.450.000đ"))

        val priciest = ask("Mẫu giày nào đắt nhất cửa hàng?")
        assertEquals("nike_gt_cut_3_dv2913", priciest.recommendedProductIds.first())
        assertTrue(priciest.reply.contains("4.490.000đ"))

        val bestSeller = ask("Mẫu giày nào bán chạy nhất tại shop?")
        assertEquals("converse_chuck_70_vintage_162058c", bestSeller.recommendedProductIds.first())
        assertTrue(bestSeller.reply.contains("3500"))
    }

    @Test
    fun test35_storeInventoryOverview_reportsAll7OfficialBrandsAnd13Products() {
        val res = ask("Cửa hàng hiện có bao nhiêu sản phẩm và bao nhiêu thương hiệu?")
        assertTrue("Phải báo đủ 7 thương hiệu lớn (không hardcode 6)", res.reply.contains("7 thương hiệu"))
        assertTrue("Phải báo đúng 13 mẫu giày đang mở bán", res.reply.contains("13 mẫu"))
        assertTrue(res.reply.contains("Reebok"))
        assertTrue(res.reply.contains("New Balance"))
        assertFalse(res.reply.contains("6 thương hiệu"))
    }

    @Test
    fun test36_greetingThanksAndEndingConversationLifecycle() {
        val hi = ask("Xin chào")
        assertTrue(hi.recommendedProductIds.isEmpty())
        assertNull(hi.eventCode)

        val thanks = ask("Cảm ơn shop")
        assertTrue(thanks.recommendedProductIds.isEmpty())
        assertNull(thanks.eventCode)

        val end = ask("Tạm biệt, kết thúc cuộc trò chuyện")
        assertEquals("AI_ENDED_RATING", end.eventCode)
    }

    @Test
    fun test37_offTopicQuery_politelyRedirectsWithZeroProductRecommendations() {
        val res = ask("Hôm nay thời tiết Hà Nội bao nhiêu độ, chỉ mình cách nấu phở bò")
        assertTrue("Câu hỏi ngoài lề không được đính kèm thẻ giày ngẫu nhiên", res.recommendedProductIds.isEmpty())
        assertTrue(res.reply.contains("SoleSense"))
    }

    @Test
    fun test38_systemInstructionAndJsonPostValidation_zeroHallucinationGuarantee() {
        val sysPrompt = CatalogQueryAnalyzer.buildSystemInstruction(catalog, vouchers, brands, categories)
        assertTrue("System prompt phải chứa bảng size 36..45", sysPrompt.contains("Size 36 EU") && sysPrompt.contains("Size 45 EU"))
        assertTrue("System prompt phải chứa hướng dẫn chân bè", sysPrompt.contains("chân bè"))
        assertTrue("System prompt phải chứa chính sách 7 ngày, VietQR 5 phút, ship 30.000đ/60.000đ",
            sysPrompt.contains("7 ngày") && sysPrompt.contains("5 phút") && sysPrompt.contains("30.000đ") && sysPrompt.contains("60.000đ"))
        assertTrue("System prompt phải chứa voucher đang hoạt động", sysPrompt.contains("SOLE200") && sysPrompt.contains("RUNNING15"))
        assertFalse("System prompt không được chứa voucher đã hết hạn/đã tắt", sysPrompt.contains("EXPIRED2025") || sysPrompt.contains("VOUCHER_TAT"))
        assertTrue("System prompt phải chứa đủ 7 thương hiệu", sysPrompt.contains("Reebok") && sysPrompt.contains("New Balance"))
        assertTrue("System prompt phải có Few-Shot JSON examples", sysPrompt.contains("Ví dụ 1") && sysPrompt.contains("Ví dụ 2"))

        // Kiểm tra parse JSON bọc trong markdown ```json ... ``` kèm ID ảo + sản phẩm hết hàng
        val outOfStockProd = catalog.first().product.copy(productId = "oos_prod_1", totalStockQuantity = 0, status = "OUT_OF_STOCK")
        val extendedProducts = catalog.map { it.product } + outOfStockProd
        val rawFencedJson = """
            ```json
            {
              "reply": "Mình gợi ý Pegasus 41 cho bạn.",
              "recommendations": [
                {"productId": "nike_pegasus_41_fd2722_102", "reason": "Đa năng • 3,2tr", "explanations": ["Êm ái", "Còn size 41"]},
                {"productId": "hallucinated_fake_shoe_999", "reason": "ID bịa đặt", "explanations": []},
                {"productId": "oos_prod_1", "reason": "Còn nhiều hàng", "explanations": ["Test"]}
              ],
              "suggestedQuestions": ["Chân 25.5cm đi size mấy?"]
            }
            ```
        """.trimIndent()

        val parsed = CatalogQueryAnalyzer.parseStructuredAiOutput(rawFencedJson, extendedProducts, catalog)
        assertNotNull(parsed)
        assertEquals(listOf("nike_pegasus_41_fd2722_102", "oos_prod_1"), parsed!!.recommendedProductIds)
        assertFalse("hallucinated_fake_shoe_999" in parsed.recommendedProductIds)
        assertEquals("Hậu kiểm phải tự động ghi đè nhãn 'Tạm hết hàng' khi stock=0", "Tạm hết hàng", parsed.recommendationReasons["oos_prod_1"])
    }
}
