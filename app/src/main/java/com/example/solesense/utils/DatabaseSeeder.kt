package com.example.solesense.utils

import android.util.Log
import com.example.solesense.model.catalog.Brand
import com.example.solesense.model.catalog.Category
import com.example.solesense.model.catalog.Product
import com.example.solesense.model.catalog.Variant
import com.example.solesense.model.order.Voucher
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import java.util.Date

data class CatalogSeedReport(
    val success: Boolean,
    val addedProducts: Int = 0,
    val repairedVariantProducts: Int = 0,
    val skippedExistingProducts: Int = 0,
    val totalCatalogProducts: Int = 0,
    val message: String = ""
)

class DatabaseSeeder {
    private val db = FirebaseFirestore.getInstance()
    private val auth = FirebaseAuth.getInstance()

    private data class ColorwaySpec(
        val keyPrefix: String,
        val color: String,
        val imageUrl: String,
        val skuCode: String,
        val price: Double,
        val sizeStockAndSold: List<Triple<String, Int, Int>>
    )

    companion object {
        private const val TAG = "DatabaseSeeder"
        const val CURRENT_CATALOG_VERSION = 11
        const val EXPECTED_CATALOG_COUNT = 48
        private val seedMutex = Mutex()

        private fun buildVariants(colorways: List<ColorwaySpec>, now: Timestamp): List<Variant> {
            return colorways.flatMap { spec ->
                spec.sizeStockAndSold.map { (size, stock, sold) ->
                    Variant(
                        variantId = "${spec.keyPrefix}_$size",
                        sku = "${spec.skuCode}-$size",
                        color = spec.color,
                        size = size,
                        imageUrls = listOf(spec.imageUrl),
                        price = spec.price,
                        stock = stock,
                        soldCount = sold,
                        status = if (stock > 0) "ACTIVE" else "OUT_OF_STOCK",
                        createdAt = now,
                        updatedAt = now
                    )
                }
            }
        }

        private fun buildEntry(
            productId: String,
            name: String,
            brandId: String,
            categoryId: String,
            description: String,
            basePrice: Double,
            salePrice: Double?,
            gender: String,
            purpose: String,
            material: String,
            weightKg: Double,
            cushioning: String,
            terrain: String,
            rating: Double,
            reviewCount: Int,
            colorways: List<ColorwaySpec>,
            now: Timestamp,
            soldOverride: Int? = null
        ): Pair<Product, List<Variant>> {
            val variants = buildVariants(colorways, now)
            val totalStock = variants.sumOf { it.stock }
            val totalSold = soldOverride ?: variants.sumOf { it.soldCount }
            val galleryImages = colorways.map { it.imageUrl }.distinct()
            val product = Product(
                productId = productId,
                name = name,
                brandId = brandId,
                categoryId = categoryId,
                description = description,
                basePrice = basePrice,
                salePrice = salePrice,
                gender = gender,
                purpose = purpose,
                material = material,
                weight = weightKg,
                cushioning = cushioning,
                terrain = terrain,
                imageUrls = galleryImages,
                rating = rating,
                reviewCount = reviewCount,
                totalSoldCount = totalSold,
                totalStockQuantity = totalStock,
                status = if (totalStock > 0) "ACTIVE" else "OUT_OF_STOCK",
                createdAt = now,
                updatedAt = now
            )
            return product to variants
        }

        /**
         * Danh sách 48 mẫu giày chính hãng (7 thương hiệu × 4 danh mục) kèm 270 biến thể
         * Màu × Size từ EU 36 đến EU 44 với URL ảnh CDN đã xác thực HTTP 200.
         * Hàm thuần để unit test có thể kiểm chứng tính toàn vẹn schema trước khi build.
         */
        internal fun buildRichCatalogEntries(now: Timestamp): List<Pair<Product, List<Variant>>> {
            // 13 mẫu gốc (giữ nguyên productId & variantId để tương thích lịch sử đơn/review)
            val imgPegasusWhite = "https://static.nike.com/a/images/t_PDP_1728_v1/f_auto,q_auto:eco/887859e5-9b50-4c19-a9bb-733f55f88cb2/AIR+ZOOM+PEGASUS+41.png"
            val imgPegasusBlack = "https://static.nike.com/a/images/t_PDP_1728_v1/f_auto,q_auto:eco/350e7f3a-979a-402b-9396-a8a998dd76ab/AIR+ZOOM+PEGASUS+41.png"
            val imgAm270Black = "https://static.nike.com/a/images/t_PDP_1728_v1/f_auto,q_auto:eco/awjogtdnqxniqqk0wpgf/AIR+MAX+270.png"
            val imgAm270White = "https://static.nike.com/a/images/t_PDP_1728_v1/f_auto,q_auto:eco/pyyixbczj6u5kiwhpjik/AIR+MAX+270.png"
            val imgGtCut3White = "https://images.unsplash.com/photo-1542291026-7eec264c27ff?auto=format&fit=crop&w=900&q=85"
            val imgUb5White = "https://assets.adidas.com/images/w_600,f_auto,q_auto/ff67e3405f7f46eca232d3aa4e0b78e9_9366/Giay_Ultraboost_5_trang_ID8810_HM1.jpg"
            val imgUb5Grey = "https://images.unsplash.com/photo-1608231387042-66d1773070a5?auto=format&fit=crop&w=900&q=85"
            val imgSambaWhite = "https://assets.adidas.com/images/h_840,f_auto,q_auto,fl_lossy,c_fill,g_auto/3bbecbdf584e40398446a8bf0117cf62_9366/Samba_OG_Shoes_White_B75806_01_standard.jpg"
            val imgSupernovaBlue = "https://images.unsplash.com/photo-1595950653106-6c9ebd614d3a?auto=format&fit=crop&w=900&q=85"
            val imgNimbus26 = "https://images.asics.com/is/image/asics/1011B794_400_SR_RT_GLB"
            val imgKayano30 = "https://images.asics.com/is/image/asics/1011B548_002_SR_RT_GLB"
            val imgNb574 = "https://nb.scene7.com/is/image/NB/ml574evw_nb_02_i"
            val imgNb1080 = "https://nb.scene7.com/is/image/NB/m1080k13_nb_02_i"
            val imgChuck70 = "https://images.unsplash.com/photo-1607522370275-f14206abe5d3?auto=format&fit=crop&w=900&q=85"
            val imgRsx = "https://images.puma.com/image/upload/f_auto,q_auto,b_rgb:fafafa,w_600,h_600/global/390776/01/sv01/fnd/VNM/fmt/png"
            val imgDeviate2 = "https://images.puma.com/image/upload/f_auto,q_auto,b_rgb:fafafa,w_600,h_600/global/376807/01/sv01/fnd/VNM/fmt/png"

            // 35 mẫu mới bổ sung (CDN chính hãng Nike / FootLocker EBFL2 / ASICS / NB Scene7 / Puma)
            val imgAf1White = "https://static.nike.com/a/images/t_PDP_1728_v1/f_auto,q_auto:eco/b7d9211c-26e7-431a-ac24-b0540fb3c00f/AIR+FORCE+1+%2707.png"
            val imgAf1Black = "https://images.footlocker.com/is/image/EBFL2/15122001_a1?wid=700&hei=700&fmt=png-alpha"
            val imgDunkBlue = "https://images.footlocker.com/is/image/EBFL2/V0833103_a1?wid=700&hei=700&fmt=png-alpha"
            val imgDunkCream = "https://images.footlocker.com/is/image/EBFL2/V0833100_a1?wid=700&hei=700&fmt=png-alpha"
            val imgAj1LowRed = "https://images.footlocker.com/is/image/EBFL2/53558066_a1?wid=700&hei=700&fmt=png-alpha"
            val imgVaporflyWhite = "https://images.footlocker.com/is/image/EBFL2/V4129100_a1?wid=700&hei=700&fmt=png-alpha"
            val imgVaporflyBlack = "https://images.footlocker.com/is/image/EBFL2/V4129001_a1?wid=700&hei=700&fmt=png-alpha"
            val imgMetcon9Black = "https://images.footlocker.com/is/image/EBFL2/Z2617001_a1?wid=700&hei=700&fmt=png-alpha"
            val imgMetcon9White = "https://images.footlocker.com/is/image/EBFL2/Z2617100_a1?wid=700&hei=700&fmt=png-alpha"
            val imgFreeMetcon5Black = "https://images.footlocker.com/is/image/EBFL2/V3949001_a1?wid=700&hei=700&fmt=png-alpha"
            val imgJa1Pastel = "https://images.footlocker.com/is/image/EBFL2/R8785001_a1?wid=700&hei=700&fmt=png-alpha"

            val imgStanSmith = "https://images.footlocker.com/is/image/EBFL2/FX5502_a1?wid=700&hei=700&fmt=png-alpha"
            val imgSuperstar = "https://images.footlocker.com/is/image/EBFL2/EG4958_a1?wid=700&hei=700&fmt=png-alpha"
            val imgForumLow = "https://images.footlocker.com/is/image/EBFL2/FY7756_a1?wid=700&hei=700&fmt=png-alpha"
            val imgBoston12Grey = "https://images.footlocker.com/is/image/EBFL2/ID4233_a1?wid=700&hei=700&fmt=png-alpha"
            val imgBoston12White = "https://images.footlocker.com/is/image/EBFL2/HQ3693_a1?wid=700&hei=700&fmt=png-alpha"
            val imgAdizeroSlBlack = "https://images.footlocker.com/is/image/EBFL2/HQ1348_a1?wid=700&hei=700&fmt=png-alpha"
            val imgAe1Peach = "https://images.footlocker.com/is/image/EBFL2/IF1859_a1?wid=700&hei=700&fmt=png-alpha"
            val imgAe1White = "https://images.footlocker.com/is/image/EBFL2/IF1857_a1?wid=700&hei=700&fmt=png-alpha"
            val imgAe1Blue = "https://images.footlocker.com/is/image/EBFL2/IF1860_a1?wid=700&hei=700&fmt=png-alpha"
            val imgDame8Purple = "https://images.footlocker.com/is/image/EBFL2/GY0383_a1?wid=700&hei=700&fmt=png-alpha"

            val imgNovablast4Navy = "https://images.asics.com/is/image/asics/1011B693_400_SR_RT_GLB"
            val imgNovablast4Black = "https://images.asics.com/is/image/asics/1011B693_001_SR_RT_GLB"
            val imgNovablast4White = "https://images.asics.com/is/image/asics/1011B693_100_SR_RT_GLB"
            val imgGel1130White = "https://images.asics.com/is/image/asics/1201A256_113_SR_RT_GLB"
            val imgGel1130Black = "https://images.asics.com/is/image/asics/1201A256_002_SR_RT_GLB"
            val imgMetaspeedRed = "https://images.asics.com/is/image/asics/1013A123_600_SR_RT_GLB"
            val imgMetaspeedBlue = "https://images.asics.com/is/image/asics/1013A123_400_SR_RT_GLB"
            val imgCumulus26Black = "https://images.asics.com/is/image/asics/1011B792_001_SR_RT_GLB"

            val imgNb550Green = "https://nb.scene7.com/is/image/NB/bb550wt1_nb_02_i"
            val imgNb550Grey = "https://nb.scene7.com/is/image/NB/bb550pb1_nb_02_i"
            val imgNb2002rRain = "https://nb.scene7.com/is/image/NB/m2002rda_nb_02_i"
            val imgNb2002rSteel = "https://nb.scene7.com/is/image/NB/m2002rst_nb_02_i"
            val imgNb2002rCream = "https://nb.scene7.com/is/image/NB/m2002rsa_nb_02_i"
            val imgNb9060Cream = "https://nb.scene7.com/is/image/NB/u9060eca_nb_02_i"
            val imgNb9060Grey = "https://nb.scene7.com/is/image/NB/u9060gry_nb_02_i"
            val imgNbRebel4Black = "https://nb.scene7.com/is/image/NB/mfcxlb4_nb_02_i"

            val imgRunStarHikeBlack = "https://images.footlocker.com/is/image/EBFL2/166800C_a1?wid=700&hei=700&fmt=png-alpha"
            val imgRunStarHikeWhite = "https://images.footlocker.com/is/image/EBFL2/166799C_a1?wid=700&hei=700&fmt=png-alpha"
            val imgAllStarLiftBlack = "https://images.footlocker.com/is/image/EBFL2/560250C_a1?wid=700&hei=700&fmt=png-alpha"
            val imgAllStarLiftWhite = "https://images.footlocker.com/is/image/EBFL2/560251C_a1?wid=700&hei=700&fmt=png-alpha"
            val imgRunStarLegacyBlack = "https://images.footlocker.com/is/image/EBFL2/A00869C_a1?wid=700&hei=700&fmt=png-alpha"

            val imgPumaSuedeBlack = "https://images.puma.com/image/upload/f_auto,q_auto,b_rgb:fafafa,w_600,h_600/global/374915/01/sv01/fnd/VNM/fmt/png"
            val imgPumaSuedeRed = "https://images.puma.com/image/upload/f_auto,q_auto,b_rgb:fafafa,w_600,h_600/global/374915/02/sv01/fnd/VNM/fmt/png"
            val imgPumaPalermoRed = "https://images.puma.com/image/upload/f_auto,q_auto,b_rgb:fafafa,w_600,h_600/global/396463/01/sv01/fnd/VNM/fmt/png"
            val imgPumaVelocity3Black = "https://images.puma.com/image/upload/f_auto,q_auto,b_rgb:fafafa,w_600,h_600/global/377748/01/sv01/fnd/VNM/fmt/png"
            val imgPumaVelocity3Navy = "https://images.puma.com/image/upload/f_auto,q_auto,b_rgb:fafafa,w_600,h_600/global/377748/02/sv01/fnd/VNM/fmt/png"
            val imgPumaMb03Grey = "https://images.puma.com/image/upload/f_auto,q_auto,b_rgb:fafafa,w_600,h_600/global/379235/01/sv01/fnd/VNM/fmt/png"
            val imgPumaMb03Toxic = "https://images.puma.com/image/upload/f_auto,q_auto,b_rgb:fafafa,w_600,h_600/global/379330/01/sv01/fnd/VNM/fmt/png"
            val imgPumaFuse2Grey = "https://images.puma.com/image/upload/f_auto,q_auto,b_rgb:fafafa,w_600,h_600/global/376151/01/sv01/fnd/VNM/fmt/png"
            val imgPumaFuse2Red = "https://images.puma.com/image/upload/f_auto,q_auto,b_rgb:fafafa,w_600,h_600/global/376151/02/sv01/fnd/VNM/fmt/png"
            val imgPumaPwrNitroBlack = "https://images.puma.com/image/upload/f_auto,q_auto,b_rgb:fafafa,w_600,h_600/global/378687/01/sv01/fnd/VNM/fmt/png"

            val imgReebokClubCVintage = "https://images.footlocker.com/is/image/EBFL2/GX3687_a1?wid=700&hei=700&fmt=png-alpha"
            val imgReebokClubCWhite = "https://images.footlocker.com/is/image/EBFL2/AR0456_a1?wid=700&hei=700&fmt=png-alpha"
            val imgReebokClassicWhite = "https://images.footlocker.com/is/image/EBFL2/GY0952_a1?wid=700&hei=700&fmt=png-alpha"
            val imgReebokClassicGum = "https://images.footlocker.com/is/image/EBFL2/49797_a1?wid=700&hei=700&fmt=png-alpha"
            val imgReebokQuestionMid = "https://images.footlocker.com/is/image/EBFL2/GX0227_a1?wid=700&hei=700&fmt=png-alpha"
            val imgReebokPumpOmni = "https://images.footlocker.com/is/image/EBFL2/G57539_a1?wid=700&hei=700&fmt=png-alpha"

            return listOf(
                // =============================================================
                // A. 13 MẪU GỐC (GIỮ NGUYÊN ID ĐỂ BẢO TOÀN DỮ LIỆU ĐƠN HÀNG)
                // =============================================================
                // 1. Nike Pegasus 41
                Pair(
                    Product(
                        productId = "nike_pegasus_41_fd2722_102",
                        name = "Nike Pegasus 41",
                        brandId = "nike",
                        categoryId = "running",
                        description = "Giày chạy bộ đường nhựa huyền thoại, trang bị đệm bọt ReactX cải tiến tăng 13% hoàn trả năng lượng cùng bộ đôi đệm Air Zoom ở mũi và gót chân.",
                        basePrice = 3829000.0,
                        salePrice = 3200000.0,
                        gender = "UNISEX",
                        purpose = "Chạy bộ hàng ngày, luyện tập cự ly 5km - 21km",
                        material = "Engineered Mesh thoáng khí",
                        weight = 0.297,
                        cushioning = "ReactX Foam + Dual Air Zoom",
                        terrain = "Đường nhựa (Road)",
                        imageUrls = listOf(imgPegasusWhite, imgPegasusBlack),
                        rating = 4.8,
                        reviewCount = 142,
                        totalSoldCount = 310,
                        totalStockQuantity = 24,
                        status = "ACTIVE",
                        createdAt = now,
                        updatedAt = now
                    ),
                    listOf(
                        Variant(variantId = "peg41_white_40", sku = "FD2722-102-40", color = "Trắng Bạc", size = "40", imageUrls = listOf(imgPegasusWhite), price = 3200000.0, stock = 6, soldCount = 80, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "peg41_white_41", sku = "FD2722-102-41", color = "Trắng Bạc", size = "41", imageUrls = listOf(imgPegasusWhite), price = 3200000.0, stock = 11, soldCount = 120, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "peg41_white_42", sku = "FD2722-102-42", color = "Trắng Bạc", size = "42", imageUrls = listOf(imgPegasusWhite), price = 3200000.0, stock = 5, soldCount = 70, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "peg41_black_41", sku = "FD2722-001-41", color = "Đen Trắng", size = "41", imageUrls = listOf(imgPegasusBlack), price = 3200000.0, stock = 2, soldCount = 40, status = "ACTIVE", createdAt = now, updatedAt = now)
                    )
                ),

                // 2. Nike Air Max 270
                Pair(
                    Product(
                        productId = "nike_air_max_270_ah8050",
                        name = "Nike Air Max 270",
                        brandId = "nike",
                        categoryId = "lifestyle",
                        description = "Mẫu sneaker thời trang với túi đệm Max Air cao 32mm ở gót chân - túi đệm lớn nhất từng có của Nike, mang lại cảm giác êm ái bồng bềnh suốt cả ngày.",
                        basePrice = 4490000.0,
                        salePrice = 3590000.0,
                        gender = "MEN",
                        purpose = "Đi chơi, dạo phố, phong cách sneakerhead năng động",
                        material = "Vải dệt Knit co giãn",
                        weight = 0.312,
                        cushioning = "Túi khí Max Air 270 độ siêu nảy",
                        terrain = "Đô thị (City)",
                        imageUrls = listOf(imgAm270Black, imgAm270White),
                        rating = 4.7,
                        reviewCount = 198,
                        totalSoldCount = 450,
                        totalStockQuantity = 29,
                        status = "ACTIVE",
                        createdAt = now,
                        updatedAt = now
                    ),
                    listOf(
                        Variant(variantId = "am270_black_40", sku = "AH8050-002-40", color = "Đen Đỏ", size = "40", imageUrls = listOf(imgAm270Black), price = 3590000.0, stock = 8, soldCount = 120, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "am270_black_41", sku = "AH8050-002-41", color = "Đen Đỏ", size = "41", imageUrls = listOf(imgAm270Black), price = 3590000.0, stock = 12, soldCount = 180, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "am270_black_42", sku = "AH8050-002-42", color = "Đen Đỏ", size = "42", imageUrls = listOf(imgAm270Black), price = 3590000.0, stock = 4, soldCount = 90, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "am270_white_41", sku = "AH8050-100-41", color = "Trắng Tinh", size = "41", imageUrls = listOf(imgAm270White), price = 3590000.0, stock = 5, soldCount = 60, status = "ACTIVE", createdAt = now, updatedAt = now)
                    )
                ),

                // 3. Nike G.T. Cut 3
                Pair(
                    Product(
                        productId = "nike_gt_cut_3_dv2913",
                        name = "Nike G.T. Cut 3",
                        brandId = "nike",
                        categoryId = "basketball",
                        description = "Đôi giày bóng rổ đầu tiên được trang bị bọt ZoomX cao cấp nhất của Nike, bứt tốc thần tốc, đổi hướng sắc lẹm và kiểm soát trận đấu hoàn hảo.",
                        basePrice = 5290000.0,
                        salePrice = 4490000.0,
                        gender = "MEN",
                        purpose = "Bóng rổ chuyên nghiệp, bứt tốc và cắt hướng đột ngột",
                        material = "Lưới kỹ thuật gia cường Flywire",
                        weight = 0.345,
                        cushioning = "Bọt ZoomX toàn bàn chân",
                        terrain = "Sân bóng rổ (Court)",
                        imageUrls = listOf(imgGtCut3White),
                        rating = 4.9,
                        reviewCount = 88,
                        totalSoldCount = 180,
                        totalStockQuantity = 22,
                        status = "ACTIVE",
                        createdAt = now,
                        updatedAt = now
                    ),
                    listOf(
                        Variant(variantId = "gtcut3_white_41", sku = "DV2913-100-41", color = "Trắng Xanh", size = "41", imageUrls = listOf(imgGtCut3White), price = 4490000.0, stock = 7, soldCount = 60, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "gtcut3_white_42", sku = "DV2913-100-42", color = "Trắng Xanh", size = "42", imageUrls = listOf(imgGtCut3White), price = 4490000.0, stock = 10, soldCount = 80, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "gtcut3_white_43", sku = "DV2913-100-43", color = "Trắng Xanh", size = "43", imageUrls = listOf(imgGtCut3White), price = 4490000.0, stock = 5, soldCount = 40, status = "ACTIVE", createdAt = now, updatedAt = now)
                    )
                ),

                // 4. Adidas Ultraboost 5
                Pair(
                    Product(
                        productId = "adidas_ultraboost_5_white",
                        name = "Giày Ultraboost 5",
                        brandId = "adidas",
                        categoryId = "running",
                        description = "Giày chạy bộ đỉnh cao với công nghệ đệm Light BOOST V2 nhẹ hơn 30%, khung Torsion System chống vặn xoắn và mặt đế cao su Continental Rubber bám đường bền bỉ.",
                        basePrice = 4900000.0,
                        salePrice = 2450000.0,
                        gender = "UNISEX",
                        purpose = "Chạy bộ êm ái, bảo vệ khớp gối, đi bộ đường dài",
                        material = "Primeknit dệt kim ôm chân",
                        weight = 0.292,
                        cushioning = "Light BOOST V2 hoàn trả năng lượng",
                        terrain = "Đường nhựa & Máy chạy",
                        imageUrls = listOf(imgUb5White, imgUb5Grey),
                        rating = 4.7,
                        reviewCount = 615,
                        totalSoldCount = 1500,
                        totalStockQuantity = 36,
                        status = "ACTIVE",
                        createdAt = now,
                        updatedAt = now
                    ),
                    listOf(
                        Variant(variantId = "ub5_white_40", sku = "ID8810-WHT-40", color = "Trắng/Hồng", size = "40", imageUrls = listOf(imgUb5White), price = 2450000.0, stock = 15, soldCount = 500, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "ub5_white_41", sku = "ID8810-WHT-41", color = "Trắng/Hồng", size = "41", imageUrls = listOf(imgUb5White), price = 2450000.0, stock = 1, soldCount = 700, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "ub5_white_42", sku = "ID8810-WHT-42", color = "Trắng/Hồng", size = "42", imageUrls = listOf(imgUb5White), price = 2450000.0, stock = 0, soldCount = 300, status = "OUT_OF_STOCK", createdAt = now, updatedAt = now),
                        Variant(variantId = "ub5_grey_40", sku = "ID8812-GRY-40", color = "Xám Bạc", size = "40", imageUrls = listOf(imgUb5Grey), price = 2450000.0, stock = 20, soldCount = 120, status = "ACTIVE", createdAt = now, updatedAt = now)
                    )
                ),

                // 5. Adidas Samba OG
                Pair(
                    Product(
                        productId = "adidas_samba_og_b75806",
                        name = "Adidas Samba OG",
                        brandId = "adidas",
                        categoryId = "lifestyle",
                        description = "Đôi sneaker biểu tượng vượt thời gian từ sân cỏ bóng đá thập niên 50 đến trào lưu thời trang đường phố toàn cầu, sở hữu chất liệu da cao cấp và mũi da lộn chữ T kinh điển.",
                        basePrice = 2700000.0,
                        salePrice = null,
                        gender = "UNISEX",
                        purpose = "Sneaker cổ điển vintage, đi học, đi làm, phối đồ casual",
                        material = "Da hạt cao cấp + Mũi da lộn chữ T",
                        weight = 0.310,
                        cushioning = "Đế cao su gum truyền thống",
                        terrain = "Đường phố",
                        imageUrls = listOf(imgSambaWhite),
                        rating = 4.8,
                        reviewCount = 890,
                        totalSoldCount = 2200,
                        totalStockQuantity = 40,
                        status = "ACTIVE",
                        createdAt = now,
                        updatedAt = now
                    ),
                    listOf(
                        Variant(variantId = "samba_white_39", sku = "B75806-39", color = "Trắng Đen", size = "39", imageUrls = listOf(imgSambaWhite), price = 2700000.0, stock = 6, soldCount = 400, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "samba_white_40", sku = "B75806-40", color = "Trắng Đen", size = "40", imageUrls = listOf(imgSambaWhite), price = 2700000.0, stock = 12, soldCount = 600, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "samba_white_41", sku = "B75806-41", color = "Trắng Đen", size = "41", imageUrls = listOf(imgSambaWhite), price = 2700000.0, stock = 15, soldCount = 800, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "samba_white_42", sku = "B75806-42", color = "Trắng Đen", size = "42", imageUrls = listOf(imgSambaWhite), price = 2700000.0, stock = 7, soldCount = 400, status = "ACTIVE", createdAt = now, updatedAt = now)
                    )
                ),

                // 6. Adidas Supernova Rise
                Pair(
                    Product(
                        productId = "adidas_supernova_rise_ig5840",
                        name = "Adidas Supernova Rise",
                        brandId = "adidas",
                        categoryId = "running",
                        description = "Mẫu giày chạy bộ phục hồi đạt nhiều giải thưởng quốc tế, sử dụng đệm Dreamstrike+ mật độ sinh học cao mang đến những bước chạy êm ái tối đa.",
                        basePrice = 3800000.0,
                        salePrice = 2990000.0,
                        gender = "MEN",
                        purpose = "Chạy bộ phục hồi, tập luyện hàng ngày êm ái",
                        material = "Sandwich Mesh đa lớp",
                        weight = 0.277,
                        cushioning = "Bọt Dreamstrike+ mật độ cao",
                        terrain = "Đường nhựa",
                        imageUrls = listOf(imgSupernovaBlue),
                        rating = 4.6,
                        reviewCount = 95,
                        totalSoldCount = 210,
                        totalStockQuantity = 19,
                        status = "ACTIVE",
                        createdAt = now,
                        updatedAt = now
                    ),
                    listOf(
                        Variant(variantId = "supernova_blue_40", sku = "IG5840-40", color = "Xanh Dạ Quang", size = "40", imageUrls = listOf(imgSupernovaBlue), price = 2990000.0, stock = 6, soldCount = 60, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "supernova_blue_41", sku = "IG5840-41", color = "Xanh Dạ Quang", size = "41", imageUrls = listOf(imgSupernovaBlue), price = 2990000.0, stock = 9, soldCount = 100, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "supernova_blue_42", sku = "IG5840-42", color = "Xanh Dạ Quang", size = "42", imageUrls = listOf(imgSupernovaBlue), price = 2990000.0, stock = 4, soldCount = 50, status = "ACTIVE", createdAt = now, updatedAt = now)
                    )
                ),

                // 7. ASICS Gel-Nimbus 26
                Pair(
                    Product(
                        productId = "asics_gel_nimbus_26_1011b794",
                        name = "ASICS Gel-Nimbus 26",
                        brandId = "asics",
                        categoryId = "running",
                        description = "Được mệnh danh là 'đôi giày chạy êm nhất hành tinh', tích hợp công nghệ PureGEL mềm hơn 65% cùng bọt FF BLAST PLUS ECO đàn hồi bền vững.",
                        basePrice = 4290000.0,
                        salePrice = 3690000.0,
                        gender = "UNISEX",
                        purpose = "Chạy marathon, chạy cự ly dài 21km - 42km, tiếp đất siêu êm",
                        material = "Knit dệt co giãn cao cấp",
                        weight = 0.304,
                        cushioning = "PureGEL + Bọt FF BLAST PLUS ECO",
                        terrain = "Đường nhựa (Road)",
                        imageUrls = listOf(imgNimbus26),
                        rating = 4.9,
                        reviewCount = 160,
                        totalSoldCount = 340,
                        totalStockQuantity = 26,
                        status = "ACTIVE",
                        createdAt = now,
                        updatedAt = now
                    ),
                    listOf(
                        Variant(variantId = "nimbus26_blue_40", sku = "1011B794-400-40", color = "Xanh Navy", size = "40", imageUrls = listOf(imgNimbus26), price = 3690000.0, stock = 7, soldCount = 80, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "nimbus26_blue_41", sku = "1011B794-400-41", color = "Xanh Navy", size = "41", imageUrls = listOf(imgNimbus26), price = 3690000.0, stock = 11, soldCount = 150, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "nimbus26_blue_42", sku = "1011B794-400-42", color = "Xanh Navy", size = "42", imageUrls = listOf(imgNimbus26), price = 3690000.0, stock = 5, soldCount = 70, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "nimbus26_blue_43", sku = "1011B794-400-43", color = "Xanh Navy", size = "43", imageUrls = listOf(imgNimbus26), price = 3690000.0, stock = 3, soldCount = 40, status = "ACTIVE", createdAt = now, updatedAt = now)
                    )
                ),

                // 8. ASICS Gel-Kayano 30
                Pair(
                    Product(
                        productId = "asics_gel_kayano_30_1011b548",
                        name = "ASICS Gel-Kayano 30",
                        brandId = "asics",
                        categoryId = "running",
                        description = "Dòng giày chạy chuyên hỗ trợ kiểm soát chuyển động tốt nhất của ASICS, giải cứu bàn chân bẹt nhờ cấu trúc ổn định sinh học 4D GUIDANCE SYSTEM.",
                        basePrice = 4490000.0,
                        salePrice = 3890000.0,
                        gender = "MEN",
                        purpose = "Chạy bộ cho người chân bẹt, hỗ trợ chống sụp vòm cổ chân",
                        material = "Engineered Stretch Mesh",
                        weight = 0.303,
                        cushioning = "4D GUIDANCE SYSTEM + PureGEL",
                        terrain = "Đường nhựa",
                        imageUrls = listOf(imgKayano30),
                        rating = 4.8,
                        reviewCount = 120,
                        totalSoldCount = 280,
                        totalStockQuantity = 21,
                        status = "ACTIVE",
                        createdAt = now,
                        updatedAt = now
                    ),
                    listOf(
                        Variant(variantId = "kayano30_black_40", sku = "1011B548-002-40", color = "Đen Bạc", size = "40", imageUrls = listOf(imgKayano30), price = 3890000.0, stock = 5, soldCount = 70, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "kayano30_black_41", sku = "1011B548-002-41", color = "Đen Bạc", size = "41", imageUrls = listOf(imgKayano30), price = 3890000.0, stock = 10, soldCount = 130, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "kayano30_black_42", sku = "1011B548-002-42", color = "Đen Bạc", size = "42", imageUrls = listOf(imgKayano30), price = 3890000.0, stock = 6, soldCount = 80, status = "ACTIVE", createdAt = now, updatedAt = now)
                    )
                ),

                // 9. New Balance 574 Core
                Pair(
                    Product(
                        productId = "nb_574_core_ml574evw",
                        name = "New Balance 574 Core",
                        brandId = "newbalance",
                        categoryId = "lifestyle",
                        description = "Thiết kế giày sneaker di sản đại diện cho phong cách tối giản thanh lịch của New Balance, kết hợp đệm bọt EVA êm ái cùng vành bảo vệ gót ENCAP danh tiếng.",
                        basePrice = 2395000.0,
                        salePrice = 1890000.0,
                        gender = "UNISEX",
                        purpose = "Sneaker cổ điển biểu tượng của New Balance, đi học, đi chơi",
                        material = "Da lộn Suede + Lưới dệt Mesh",
                        weight = 0.335,
                        cushioning = "Viền ENCAP bền bỉ + Đệm EVA",
                        terrain = "Đô thị",
                        imageUrls = listOf(imgNb574),
                        rating = 4.7,
                        reviewCount = 520,
                        totalSoldCount = 1800,
                        totalStockQuantity = 37,
                        status = "ACTIVE",
                        createdAt = now,
                        updatedAt = now
                    ),
                    listOf(
                        Variant(variantId = "nb574_grey_40", sku = "ML574EVW-40", color = "Xám Cổ Điển", size = "40", imageUrls = listOf(imgNb574), price = 1890000.0, stock = 8, soldCount = 450, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "nb574_grey_41", sku = "ML574EVW-41", color = "Xám Cổ Điển", size = "41", imageUrls = listOf(imgNb574), price = 1890000.0, stock = 16, soldCount = 750, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "nb574_grey_42", sku = "ML574EVW-42", color = "Xám Cổ Điển", size = "42", imageUrls = listOf(imgNb574), price = 1890000.0, stock = 7, soldCount = 380, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "nb574_navy_41", sku = "ML574EVN-41", color = "Xanh Navy", size = "41", imageUrls = listOf(imgNb574), price = 1890000.0, stock = 6, soldCount = 220, status = "ACTIVE", createdAt = now, updatedAt = now)
                    )
                ),

                // 10. New Balance Fresh Foam X 1080v13
                Pair(
                    Product(
                        productId = "nb_fresh_foam_x_1080_v13",
                        name = "New Balance Fresh Foam X 1080v13",
                        brandId = "newbalance",
                        categoryId = "running",
                        description = "Mẫu giày chạy bộ êm ái hàng đầu từ New Balance, sở hữu lớp đệm Fresh Foam X bồng bềnh dày dặn giúp mỗi sải chân nhẹ nhàng không áp lực.",
                        basePrice = 4195000.0,
                        salePrice = 3490000.0,
                        gender = "UNISEX",
                        purpose = "Chạy bộ êm ái, bồng bềnh, hỗ trợ phục hồi sau thi đấu",
                        material = "Engineered Air Mesh siêu nhẹ",
                        weight = 0.262,
                        cushioning = "Fresh Foam X bồng bềnh như mây",
                        terrain = "Đường nhựa",
                        imageUrls = listOf(imgNb1080),
                        rating = 4.8,
                        reviewCount = 145,
                        totalSoldCount = 310,
                        totalStockQuantity = 21,
                        status = "ACTIVE",
                        createdAt = now,
                        updatedAt = now
                    ),
                    listOf(
                        Variant(variantId = "nb1080_white_40", sku = "M108013W-40", color = "Trắng Xanh", size = "40", imageUrls = listOf(imgNb1080), price = 3490000.0, stock = 6, soldCount = 80, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "nb1080_white_41", sku = "M108013W-41", color = "Trắng Xanh", size = "41", imageUrls = listOf(imgNb1080), price = 3490000.0, stock = 10, soldCount = 150, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "nb1080_white_42", sku = "M108013W-42", color = "Trắng Xanh", size = "42", imageUrls = listOf(imgNb1080), price = 3490000.0, stock = 5, soldCount = 80, status = "ACTIVE", createdAt = now, updatedAt = now)
                    )
                ),

                // 11. Converse Chuck 70 Vintage Canvas
                Pair(
                    Product(
                        productId = "converse_chuck_70_vintage_162058c",
                        name = "Converse Chuck 70 Vintage Canvas",
                        brandId = "converse",
                        categoryId = "lifestyle",
                        description = "Phiên bản nâng cấp cao cấp của đôi Chuck Taylor nguyên bản thập niên 70, vải canvas 12oz siêu dày dặn, đường may gia cố tỉ mỉ và đệm lót OrthoLite êm ái cả ngày.",
                        basePrice = 2100000.0,
                        salePrice = 1690000.0,
                        gender = "UNISEX",
                        purpose = "Học sinh, sinh viên, phối đồ retro, thời trang bất hủ",
                        material = "Vải Canvas 12oz dày dặn",
                        weight = 0.390,
                        cushioning = "Lót giày đệm OrthoLite êm ái",
                        terrain = "Đường phố",
                        imageUrls = listOf(imgChuck70),
                        rating = 4.8,
                        reviewCount = 1200,
                        totalSoldCount = 3500,
                        totalStockQuantity = 44,
                        status = "ACTIVE",
                        createdAt = now,
                        updatedAt = now
                    ),
                    listOf(
                        Variant(variantId = "c70_black_39", sku = "162058C-39", color = "Đen Cổ Cao", size = "39", imageUrls = listOf(imgChuck70), price = 1690000.0, stock = 10, soldCount = 800, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "c70_black_40", sku = "162058C-40", color = "Đen Cổ Cao", size = "40", imageUrls = listOf(imgChuck70), price = 1690000.0, stock = 14, soldCount = 1100, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "c70_black_41", sku = "162058C-41", color = "Đen Cổ Cao", size = "41", imageUrls = listOf(imgChuck70), price = 1690000.0, stock = 15, soldCount = 1200, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "c70_black_42", sku = "162058C-42", color = "Đen Cổ Cao", size = "42", imageUrls = listOf(imgChuck70), price = 1690000.0, stock = 5, soldCount = 400, status = "ACTIVE", createdAt = now, updatedAt = now)
                    )
                ),

                // 12. Puma RS-X Efekt PRM
                Pair(
                    Product(
                        productId = "puma_rs_x_efekt_390776",
                        name = "Puma RS-X Efekt PRM",
                        brandId = "puma",
                        categoryId = "lifestyle",
                        description = "Phong cách thiết kế vị lai ấn tượng với các lớp phủ xếp tầng hầm hố, tôn vinh công nghệ giảm chấn Running System (RS) kinh điển từ kho lưu trữ của Puma.",
                        basePrice = 3299000.0,
                        salePrice = 2290000.0,
                        gender = "UNISEX",
                        purpose = "Sneaker chunky cá tính, dạo phố, phong cách Y2K nổi bật",
                        material = "Lưới Mesh + Da nubuck cao cấp",
                        weight = 0.380,
                        cushioning = "Running System (RS) đệm êm giảm chấn",
                        terrain = "Đường phố",
                        imageUrls = listOf(imgRsx),
                        rating = 4.6,
                        reviewCount = 130,
                        totalSoldCount = 410,
                        totalStockQuantity = 25,
                        status = "ACTIVE",
                        createdAt = now,
                        updatedAt = now
                    ),
                    listOf(
                        Variant(variantId = "rsx_white_39", sku = "390776-01-39", color = "Trắng Xám", size = "39", imageUrls = listOf(imgRsx), price = 2290000.0, stock = 5, soldCount = 80, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "rsx_white_40", sku = "390776-01-40", color = "Trắng Xám", size = "40", imageUrls = listOf(imgRsx), price = 2290000.0, stock = 8, soldCount = 120, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "rsx_white_41", sku = "390776-01-41", color = "Trắng Xám", size = "41", imageUrls = listOf(imgRsx), price = 2290000.0, stock = 9, soldCount = 150, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "rsx_white_42", sku = "390776-01-42", color = "Trắng Xám", size = "42", imageUrls = listOf(imgRsx), price = 2290000.0, stock = 3, soldCount = 60, status = "ACTIVE", createdAt = now, updatedAt = now)
                    )
                ),

                // 13. Puma Deviate Nitro 2
                Pair(
                    Product(
                        productId = "puma_deviate_nitro_2_376807",
                        name = "Puma Deviate Nitro 2",
                        brandId = "puma",
                        categoryId = "running",
                        description = "Vũ khí chạy marathon cự ly dài được tối ưu tốc độ đỉnh cao với tấm đĩa carbon INNOPLATE và lớp đệm kép bọt NITRO Elite siêu phản hồi lực.",
                        basePrice = 4199000.0,
                        salePrice = 2990000.0,
                        gender = "MEN",
                        purpose = "Chạy đua marathon cự ly 10k-42k, trợ lực bật nảy tốc độ cao",
                        material = "Lưới Mesh kỹ thuật siêu thoáng khí",
                        weight = 0.258,
                        cushioning = "NITRO Elite Foam + Tấm carbon INNOPLATE",
                        terrain = "Đường chạy (Road/Track)",
                        imageUrls = listOf(imgDeviate2),
                        rating = 4.8,
                        reviewCount = 110,
                        totalSoldCount = 250,
                        totalStockQuantity = 17,
                        status = "ACTIVE",
                        createdAt = now,
                        updatedAt = now
                    ),
                    listOf(
                        Variant(variantId = "deviate_orange_40", sku = "376807-01-40", color = "Cam Lửa", size = "40", imageUrls = listOf(imgDeviate2), price = 2990000.0, stock = 5, soldCount = 70, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "deviate_orange_41", sku = "376807-01-41", color = "Cam Lửa", size = "41", imageUrls = listOf(imgDeviate2), price = 2990000.0, stock = 8, soldCount = 120, status = "ACTIVE", createdAt = now, updatedAt = now),
                        Variant(variantId = "deviate_orange_42", sku = "376807-01-42", color = "Cam Lửa", size = "42", imageUrls = listOf(imgDeviate2), price = 2990000.0, stock = 4, soldCount = 60, status = "ACTIVE", createdAt = now, updatedAt = now)
                    )
                ),

                // =============================================================
                // B. 35 MẪU GIÀY MỚI BỔ SUNG ĐA DẠNG 7 HÃNG & 4 DANH MỤC (14..48)
                // =============================================================

                // --- NIKE (+7) ---
                // 14. Nike Air Force 1 '07
                buildEntry(
                    productId = "nike_air_force_1_07_cw2288",
                    name = "Nike Air Force 1 '07",
                    brandId = "nike",
                    categoryId = "lifestyle",
                    description = "Biểu tượng sneaker bóng rổ đường phố bất hủ từ năm 1982 với lớp da mịn sang trọng, mũi giày đục lỗ thoáng khí và bộ đệm Air giấu kín êm ái cả ngày dài.",
                    basePrice = 2990000.0,
                    salePrice = 2590000.0,
                    gender = "UNISEX",
                    purpose = "Sneaker quốc dân đi học, đi làm, dạo phố mọi phong cách",
                    material = "Da thật phủ tổng hợp bền bỉ",
                    weightKg = 0.420,
                    cushioning = "Đệm Nike Air toàn đế + Cupsole cao su",
                    terrain = "Đường phố (Street)",
                    rating = 4.9,
                    reviewCount = 960,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "af1_white",
                            color = "Trắng Tinh",
                            imageUrl = imgAf1White,
                            skuCode = "CW2288-111",
                            price = 2590000.0,
                            sizeStockAndSold = listOf(
                                Triple("37", 6, 320),
                                Triple("38", 8, 410),
                                Triple("39", 10, 480),
                                Triple("40", 14, 620),
                                Triple("41", 16, 710),
                                Triple("42", 0, 290),
                                Triple("43", 5, 180)
                            )
                        ),
                        ColorwaySpec(
                            keyPrefix = "af1_black",
                            color = "Đen Tuyền",
                            imageUrl = imgAf1Black,
                            skuCode = "CW2288-001",
                            price = 2590000.0,
                            sizeStockAndSold = listOf(
                                Triple("40", 7, 190),
                                Triple("41", 9, 250),
                                Triple("42", 6, 170)
                            )
                        )
                    ),
                    now = now
                ),

                // 15. Nike Dunk Low Retro
                buildEntry(
                    productId = "nike_dunk_low_retro_dd1391",
                    name = "Nike Dunk Low Retro",
                    brandId = "nike",
                    categoryId = "lifestyle",
                    description = "Thiết kế cổ thấp đậm chất retro sân bóng rổ đại học Mỹ thập niên 80, phối màu hai tông nổi bật cùng lưỡi gà đệm mút mềm mại.",
                    basePrice = 3190000.0,
                    salePrice = 2790000.0,
                    gender = "UNISEX",
                    purpose = "Đi học, trượt ván, phối đồ streetwear trẻ trung",
                    material = "Da bò trơn cao cấp",
                    weightKg = 0.365,
                    cushioning = "Đế giữa Foam nhẹ đàn hồi",
                    terrain = "Đô thị (City)",
                    rating = 4.8,
                    reviewCount = 540,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "dunk_blue",
                            color = "Xanh Royal Trắng",
                            imageUrl = imgDunkBlue,
                            skuCode = "DV0833-103",
                            price = 2790000.0,
                            sizeStockAndSold = listOf(
                                Triple("38", 5, 190),
                                Triple("39", 7, 240),
                                Triple("40", 10, 390),
                                Triple("41", 12, 460),
                                Triple("42", 8, 280)
                            )
                        ),
                        ColorwaySpec(
                            keyPrefix = "dunk_cream",
                            color = "Kem Vàng Cát",
                            imageUrl = imgDunkCream,
                            skuCode = "DV0833-100",
                            price = 2790000.0,
                            sizeStockAndSold = listOf(
                                Triple("39", 4, 110),
                                Triple("40", 7, 180)
                            )
                        )
                    ),
                    now = now
                ),

                // 16. Air Jordan 1 Low
                buildEntry(
                    productId = "nike_air_jordan_1_low_553558",
                    name = "Air Jordan 1 Low",
                    brandId = "nike",
                    categoryId = "lifestyle",
                    description = "Phối màu Đỏ Đen Chicago huyền thoại trên phom cổ thấp dễ mang hàng ngày, nổi bật logo Wings thêu gót tinh xảo và đệm Air-Sole êm ái.",
                    basePrice = 3590000.0,
                    salePrice = 3190000.0,
                    gender = "UNISEX",
                    purpose = "Sneaker biểu tượng sưu tầm, đi chơi, dạo phố nổi bật",
                    material = "Da thật kết hợp Nubuck cao cấp",
                    weightKg = 0.375,
                    cushioning = "Túi đệm Air-Sole ở gót chân",
                    terrain = "Đường phố",
                    rating = 4.9,
                    reviewCount = 430,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "aj1_red",
                            color = "Đỏ Đen Trắng",
                            imageUrl = imgAj1LowRed,
                            skuCode = "553558-066",
                            price = 3190000.0,
                            sizeStockAndSold = listOf(
                                Triple("39", 6, 260),
                                Triple("40", 9, 410),
                                Triple("41", 11, 520),
                                Triple("42", 8, 340),
                                Triple("43", 4, 120)
                            )
                        )
                    ),
                    now = now
                ),

                // 17. Nike Vaporfly 3
                buildEntry(
                    productId = "nike_vaporfly_3_dv4129",
                    name = "Nike Vaporfly 3",
                    brandId = "nike",
                    categoryId = "running",
                    description = "Siêu giày đua marathon đỉnh cao nhẹ kỷ lục (~184g), kết hợp toàn bộ lớp bọt ZoomX nguyên khối với tấm đĩa sợi carbon Flyplate đẩy người chạy về phía trước.",
                    basePrice = 6590000.0,
                    salePrice = 5690000.0,
                    gender = "UNISEX",
                    purpose = "Thi đấu marathon 21km - 42km, phá kỷ lục cá nhân (PR)",
                    material = "Sợi dệt Flyknit siêu thoáng nhẹ",
                    weightKg = 0.184,
                    cushioning = "ZoomX toàn thân + Đĩa Carbon Flyplate",
                    terrain = "Đường đua (Road Race)",
                    rating = 4.9,
                    reviewCount = 92,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "vf3_white",
                            color = "Trắng Bạc",
                            imageUrl = imgVaporflyWhite,
                            skuCode = "DV4129-100",
                            price = 5690000.0,
                            sizeStockAndSold = listOf(
                                Triple("40", 4, 48),
                                Triple("41", 6, 72),
                                Triple("42", 5, 55),
                                Triple("43", 2, 20)
                            )
                        ),
                        ColorwaySpec(
                            keyPrefix = "vf3_black",
                            color = "Đen Vàng Đồng",
                            imageUrl = imgVaporflyBlack,
                            skuCode = "DV4129-001",
                            price = 5690000.0,
                            sizeStockAndSold = listOf(
                                Triple("40", 3, 25),
                                Triple("41", 5, 40)
                            )
                        )
                    ),
                    now = now
                ),

                // 18. Nike Metcon 9
                buildEntry(
                    productId = "nike_metcon_9_dz2617",
                    name = "Nike Metcon 9",
                    brandId = "nike",
                    categoryId = "training",
                    description = "Giày tập gym & CrossFit số 1 thế giới với tấm Hyperlift cỡ lớn chống lún gót khi Squat, DeadLift và phần bọc cao su thân giày chuyên leo dây, tập nặng.",
                    basePrice = 3829000.0,
                    salePrice = 3290000.0,
                    gender = "MEN",
                    purpose = "Tập gym nâng tạ nặng (Squat/Deadlift), CrossFit, HIIT",
                    material = "Lưới kỹ thuật chịu mài mòn + Bọc cao su hông",
                    weightKg = 0.355,
                    cushioning = "Đế gót Hyperlift cứng vững + Mũi Dual-Density Foam",
                    terrain = "Phòng Gym (Indoor Floor)",
                    rating = 4.9,
                    reviewCount = 135,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "metcon9_black",
                            color = "Đen Trắng",
                            imageUrl = imgMetcon9Black,
                            skuCode = "DZ2617-001",
                            price = 3290000.0,
                            sizeStockAndSold = listOf(
                                Triple("40", 5, 45),
                                Triple("41", 8, 70),
                                Triple("42", 6, 40),
                                Triple("43", 3, 18)
                            )
                        ),
                        ColorwaySpec(
                            keyPrefix = "metcon9_white",
                            color = "Trắng Xanh",
                            imageUrl = imgMetcon9White,
                            skuCode = "DZ2617-100",
                            price = 3290000.0,
                            sizeStockAndSold = listOf(
                                Triple("40", 4, 22),
                                Triple("41", 6, 35)
                            )
                        )
                    ),
                    now = now
                ),

                // 19. Nike Free Metcon 5
                buildEntry(
                    productId = "nike_free_metcon_5_dv3949",
                    name = "Nike Free Metcon 5",
                    brandId = "nike",
                    categoryId = "training",
                    description = "Sự giao thoa hoàn hảo giữa mũi giày Nike Free linh hoạt cho chạy bộ/HIIT và phần gót Metcon bản rộng giữ thăng bằng cực chắc khi đẩy tạ.",
                    basePrice = 3490000.0,
                    salePrice = 2890000.0,
                    gender = "UNISEX",
                    purpose = "Tập gym đa năng, cardio kết hợp tạ, lớp học group-X",
                    material = "Lưới thoáng cổ chun ôm cổ chân dễ xỏ",
                    weightKg = 0.295,
                    cushioning = "Gót rộng ổn định + Rãnh uốn Nike Free linh hoạt",
                    terrain = "Phòng Gym & Sân tập",
                    rating = 4.7,
                    reviewCount = 112,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "freemet5_black",
                            color = "Đen Trắng",
                            imageUrl = imgFreeMetcon5Black,
                            skuCode = "DV3949-001",
                            price = 2890000.0,
                            sizeStockAndSold = listOf(
                                Triple("38", 4, 30),
                                Triple("39", 6, 45),
                                Triple("40", 7, 55),
                                Triple("41", 8, 60),
                                Triple("42", 5, 35)
                            )
                        )
                    ),
                    now = now
                ),

                // 20. Nike Ja 1
                buildEntry(
                    productId = "nike_ja_1_dr8785",
                    name = "Nike Ja 1",
                    brandId = "nike",
                    categoryId = "basketball",
                    description = "Mẫu giày signature đầu tiên của ngôi sao NBA Ja Morant với túi khí Zoom Air mũi chân bật nảy cực nhanh, khung ôm hai bên bảo vệ cổ chân khi tiếp đất.",
                    basePrice = 3490000.0,
                    salePrice = 2950000.0,
                    gender = "MEN",
                    purpose = "Bóng rổ tốc độ, bật cao úp rổ, di chuyển linh hoạt",
                    material = "Lưới thoáng khí gia cường dây đai bảo vệ",
                    weightKg = 0.340,
                    cushioning = "Zoom Air mũi chân + Đệm Phylon êm",
                    terrain = "Sân bóng rổ (Indoor/Outdoor)",
                    rating = 4.8,
                    reviewCount = 104,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "ja1_pastel",
                            color = "Trắng Vàng Xanh",
                            imageUrl = imgJa1Pastel,
                            skuCode = "DR8785-100",
                            price = 2950000.0,
                            sizeStockAndSold = listOf(
                                Triple("40", 4, 28),
                                Triple("41", 7, 45),
                                Triple("42", 6, 40),
                                Triple("43", 4, 24),
                                Triple("44", 3, 15)
                            )
                        )
                    ),
                    now = now
                ),

                // --- ADIDAS (+7) ---
                // 21. Adidas Stan Smith
                buildEntry(
                    productId = "adidas_stan_smith_fx5502",
                    name = "Adidas Stan Smith",
                    brandId = "adidas",
                    categoryId = "lifestyle",
                    description = "Đôi sneaker tối giản kinh điển nhất mọi thời đại với thân da trắng tinh tươm, 3 hàng lỗ đục thanh lịch và điểm nhấn gót xanh lá biểu tượng.",
                    basePrice = 2600000.0,
                    salePrice = 2190000.0,
                    gender = "UNISEX",
                    purpose = "Đi học, đi làm công sở, tối giản thanh lịch",
                    material = "Da tổng hợp Primegreen thân thiện môi trường",
                    weightKg = 0.330,
                    cushioning = "Lót OrthoLite thoáng êm + Đế cao su Cupsole",
                    terrain = "Đô thị (City)",
                    rating = 4.8,
                    reviewCount = 740,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "stansmith_green",
                            color = "Trắng Xanh Lá",
                            imageUrl = imgStanSmith,
                            skuCode = "FX5502",
                            price = 2190000.0,
                            sizeStockAndSold = listOf(
                                Triple("36", 6, 220),
                                Triple("37", 8, 310),
                                Triple("38", 10, 390),
                                Triple("39", 9, 340),
                                Triple("40", 12, 410),
                                Triple("41", 10, 290),
                                Triple("42", 5, 140)
                            )
                        )
                    ),
                    now = now
                ),

                // 22. Adidas Superstar
                buildEntry(
                    productId = "adidas_superstar_eg4958",
                    name = "Adidas Superstar",
                    brandId = "adidas",
                    categoryId = "lifestyle",
                    description = "Thiết kế mũi vỏ sò (Shell Toe) trứ danh hơn 50 năm tuổi cùng 3 sọc đen răng cưa sắc nét, dễ dàng kết hợp với mọi trang phục streetwear.",
                    basePrice = 2600000.0,
                    salePrice = 2250000.0,
                    gender = "UNISEX",
                    purpose = "Sneaker mũi sò huyền thoại, đi học, đi chơi năng động",
                    material = "Da hạt cao cấp + Mũi cao su Shell Toe",
                    weightKg = 0.360,
                    cushioning = "Đế xương cá bám đường + Lót molded êm",
                    terrain = "Đường phố",
                    rating = 4.8,
                    reviewCount = 680,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "superstar_wht",
                            color = "Trắng Đen",
                            imageUrl = imgSuperstar,
                            skuCode = "EG4958",
                            price = 2250000.0,
                            sizeStockAndSold = listOf(
                                Triple("37", 5, 190),
                                Triple("38", 7, 250),
                                Triple("39", 9, 310),
                                Triple("40", 11, 380),
                                Triple("41", 8, 290),
                                Triple("42", 6, 170)
                            )
                        )
                    ),
                    now = now
                ),

                // 23. Adidas Forum Low
                buildEntry(
                    productId = "adidas_forum_low_fy7756",
                    name = "Adidas Forum Low",
                    brandId = "adidas",
                    categoryId = "lifestyle",
                    description = "Kế thừa tinh hoa giày bóng rổ 1984 với đai dán cổ chân chữ X đặc trưng, phom dáng cứng cáp tôn dáng và phối màu trắng xanh hoàng gia retro.",
                    basePrice = 2800000.0,
                    salePrice = 2390000.0,
                    gender = "UNISEX",
                    purpose = "Phối đồ streetstyle retro, đi chơi, dạo phố",
                    material = "Da phủ lớp cao cấp + Quai dán Velcro",
                    weightKg = 0.410,
                    cushioning = "Đế Cupsole cao su cổ điển",
                    terrain = "Đường phố",
                    rating = 4.7,
                    reviewCount = 260,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "forum_blue",
                            color = "Trắng Xanh Dương",
                            imageUrl = imgForumLow,
                            skuCode = "FY7756",
                            price = 2390000.0,
                            sizeStockAndSold = listOf(
                                Triple("39", 5, 120),
                                Triple("40", 8, 210),
                                Triple("41", 9, 240),
                                Triple("42", 6, 150),
                                Triple("43", 3, 70)
                            )
                        )
                    ),
                    now = now
                ),

                // 24. Adidas Adizero Boston 12
                buildEntry(
                    productId = "adidas_adizero_boston_12_id4233",
                    name = "Adidas Adizero Boston 12",
                    brandId = "adidas",
                    categoryId = "running",
                    description = "Giày chạy tempo & marathon luyện tập tốc độ cao, kết hợp 2 lớp bọt Lightstrike Pro + Lightstrike 2.0 cùng 5 thanh sợi thủy tinh ENERGYRODS 2.0.",
                    basePrice = 4200000.0,
                    salePrice = 3590000.0,
                    gender = "UNISEX",
                    purpose = "Chạy tempo, chạy biến tốc và luyện tập half/full marathon",
                    material = "Lưới kỹ thuật siêu nhẹ thoáng khí",
                    weightKg = 0.267,
                    cushioning = "Lightstrike Pro + Thanh ENERGYRODS 2.0",
                    terrain = "Đường nhựa (Road/Track)",
                    rating = 4.9,
                    reviewCount = 132,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "boston12_grey",
                            color = "Xám Vàng Chanh",
                            imageUrl = imgBoston12Grey,
                            skuCode = "ID4233",
                            price = 3590000.0,
                            sizeStockAndSold = listOf(
                                Triple("40", 5, 45),
                                Triple("41", 8, 65),
                                Triple("42", 6, 48),
                                Triple("43", 3, 20)
                            )
                        ),
                        ColorwaySpec(
                            keyPrefix = "boston12_white",
                            color = "Trắng Đen Tím",
                            imageUrl = imgBoston12White,
                            skuCode = "HQ3693",
                            price = 3590000.0,
                            sizeStockAndSold = listOf(
                                Triple("40", 4, 30),
                                Triple("41", 6, 50)
                            )
                        )
                    ),
                    now = now
                ),

                // 25. Adidas Adizero SL
                buildEntry(
                    productId = "adidas_adizero_sl_hq1348",
                    name = "Adidas Adizero SL",
                    brandId = "adidas",
                    categoryId = "running",
                    description = "Mẫu giày chạy bộ tốc độ giá mềm thuộc gia đình Adizero, kẹp đệm Lightstrike Pro ở mũi chân giúp bật bước nhẹ nhàng và dẻo dai hàng ngày.",
                    basePrice = 3100000.0,
                    salePrice = 2290000.0,
                    gender = "MEN",
                    purpose = "Chạy bộ hàng ngày 5km - 15km, nhẹ chân giá tốt",
                    material = "Lưới Engineered Mesh tái chế",
                    weightKg = 0.244,
                    cushioning = "Lightstrike EVA + Miếng đệm Lightstrike Pro mũi chân",
                    terrain = "Đường nhựa",
                    rating = 4.6,
                    reviewCount = 188,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "adizerosl_black",
                            color = "Đen Tuyền",
                            imageUrl = imgAdizeroSlBlack,
                            skuCode = "HQ1348",
                            price = 2290000.0,
                            sizeStockAndSold = listOf(
                                Triple("40", 6, 95),
                                Triple("41", 10, 145),
                                Triple("42", 6, 85)
                            )
                        )
                    ),
                    now = now
                ),

                // 26. Adidas AE 1
                buildEntry(
                    productId = "adidas_ae_1_if1859",
                    name = "Adidas AE 1",
                    brandId = "adidas",
                    categoryId = "basketball",
                    description = "Giày bóng rổ signature đình đám của Anthony Edwards với bộ khung tổ ong TPU 3D chống trượt ngang xuất sắc và đệm kết hợp JET BOOST + Lightstrike.",
                    basePrice = 3600000.0,
                    salePrice = 3290000.0,
                    gender = "MEN",
                    purpose = "Bóng rổ đỉnh cao, giữ trụ vững, bùng nổ sức bật",
                    material = "Khung TPU tổ ong + Vải dệt Primeblue",
                    weightKg = 0.430,
                    cushioning = "JET BOOST + Lightstrike kép",
                    terrain = "Sân bóng rổ (Indoor)",
                    rating = 4.9,
                    reviewCount = 148,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "ae1_peach",
                            color = "Đen Cam Đào",
                            imageUrl = imgAe1Peach,
                            skuCode = "IF1859",
                            price = 3290000.0,
                            sizeStockAndSold = listOf(
                                Triple("40", 4, 24),
                                Triple("41", 7, 38),
                                Triple("42", 6, 32),
                                Triple("43", 4, 18),
                                Triple("44", 2, 10)
                            )
                        ),
                        ColorwaySpec(
                            keyPrefix = "ae1_white",
                            color = "Trắng Đen",
                            imageUrl = imgAe1White,
                            skuCode = "IF1857",
                            price = 3290000.0,
                            sizeStockAndSold = listOf(
                                Triple("41", 5, 25),
                                Triple("42", 4, 20)
                            )
                        ),
                        ColorwaySpec(
                            keyPrefix = "ae1_blue",
                            color = "Xanh Biển Đen",
                            imageUrl = imgAe1Blue,
                            skuCode = "IF1860",
                            price = 3290000.0,
                            sizeStockAndSold = listOf(
                                Triple("41", 4, 16),
                                Triple("42", 4, 12)
                            )
                        )
                    ),
                    now = now
                ),

                // 27. Adidas Dame 8
                buildEntry(
                    productId = "adidas_dame_8_gy0383",
                    name = "Adidas Dame 8",
                    brandId = "adidas",
                    categoryId = "basketball",
                    description = "Giày bóng rổ Damian Lillard với bộ đệm Bounce Pro mật độ kép siêu bền cho sân ngoài trời (Outdoor) lẫn trong nhà và độ bám đế đa hướng cực chắc.",
                    basePrice = 3400000.0,
                    salePrice = 2790000.0,
                    gender = "MEN",
                    purpose = "Bóng rổ sân ngoài trời và sân gỗ, êm và bền đế",
                    material = "Vải dệt thoáng khí gia cường mũi",
                    weightKg = 0.405,
                    cushioning = "Bounce Pro Dual-Density",
                    terrain = "Sân bóng rổ Outdoor/Indoor",
                    rating = 4.7,
                    reviewCount = 98,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "dame8_purple",
                            color = "Tím Vàng Chanh",
                            imageUrl = imgDame8Purple,
                            skuCode = "GY0383",
                            price = 2790000.0,
                            sizeStockAndSold = listOf(
                                Triple("41", 4, 65),
                                Triple("42", 5, 80),
                                Triple("43", 4, 50),
                                Triple("44", 2, 25)
                            )
                        )
                    ),
                    now = now
                ),

                // --- ASICS (+4) ---
                // 28. ASICS Novablast 4
                buildEntry(
                    productId = "asics_novablast_4_1011b693",
                    name = "ASICS Novablast 4",
                    brandId = "asics",
                    categoryId = "running",
                    description = "Đôi giày chạy hàng ngày được yêu thích nhất của ASICS với cấu trúc đế bật nhảy như tấm nhún Trampoline và bọt FF BLAST PLUS ECO nhẹ tênh đàn hồi.",
                    basePrice = 3890000.0,
                    salePrice = 3390000.0,
                    gender = "UNISEX",
                    purpose = "Chạy bộ hàng ngày, chạy nhịp độ vừa đến nhanh siêu nảy",
                    material = "Engineered Woven lưới dệt thoáng khí",
                    weightKg = 0.260,
                    cushioning = "FF BLAST PLUS ECO thiết kế Trampoline",
                    terrain = "Đường nhựa (Road)",
                    rating = 4.9,
                    reviewCount = 175,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "nova4_navy",
                            color = "Xanh Navy Vàng",
                            imageUrl = imgNovablast4Navy,
                            skuCode = "1011B693-400",
                            price = 3390000.0,
                            sizeStockAndSold = listOf(
                                Triple("39", 4, 24),
                                Triple("40", 6, 36),
                                Triple("41", 8, 52),
                                Triple("42", 5, 34),
                                Triple("43", 3, 18)
                            )
                        ),
                        ColorwaySpec(
                            keyPrefix = "nova4_black",
                            color = "Đen Vàng Cam",
                            imageUrl = imgNovablast4Black,
                            skuCode = "1011B693-001",
                            price = 3390000.0,
                            sizeStockAndSold = listOf(
                                Triple("40", 4, 15),
                                Triple("41", 5, 22)
                            )
                        ),
                        ColorwaySpec(
                            keyPrefix = "nova4_white",
                            color = "Trắng Xanh Ngọc",
                            imageUrl = imgNovablast4White,
                            skuCode = "1011B693-100",
                            price = 3390000.0,
                            sizeStockAndSold = listOf(
                                Triple("39", 3, 12),
                                Triple("40", 4, 18)
                            )
                        )
                    ),
                    now = now
                ),

                // 29. ASICS GEL-1130
                buildEntry(
                    productId = "asics_gel_1130_1201a256",
                    name = "ASICS GEL-1130",
                    brandId = "asics",
                    categoryId = "lifestyle",
                    description = "Mẫu sneaker retro thập niên 2000 đang gây sốt toàn cầu với thân lưới thoáng nhẹ, các đường phủ ánh bạc thời thượng và công nghệ GEL êm ái ở gót.",
                    basePrice = 2790000.0,
                    salePrice = 2490000.0,
                    gender = "UNISEX",
                    purpose = "Sneaker Y2K thời trang, đi bộ cả ngày không mỏi chân",
                    material = "Lưới thoáng khí + Da tổng hợp ánh kim",
                    weightKg = 0.305,
                    cushioning = "Đệm GEL gót chân + Thanh TRUSSTIC ổn định",
                    terrain = "Đô thị (City)",
                    rating = 4.8,
                    reviewCount = 340,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "gel1130_white",
                            color = "Trắng Bạc Nâu",
                            imageUrl = imgGel1130White,
                            skuCode = "1201A256-113",
                            price = 2490000.0,
                            sizeStockAndSold = listOf(
                                Triple("37", 5, 95),
                                Triple("38", 7, 130),
                                Triple("39", 8, 150),
                                Triple("40", 10, 180),
                                Triple("41", 9, 160),
                                Triple("42", 5, 90)
                            )
                        ),
                        ColorwaySpec(
                            keyPrefix = "gel1130_black",
                            color = "Đen Tuyền",
                            imageUrl = imgGel1130Black,
                            skuCode = "1201A256-002",
                            price = 2490000.0,
                            sizeStockAndSold = listOf(
                                Triple("40", 6, 85),
                                Triple("41", 7, 110)
                            )
                        )
                    ),
                    now = now
                ),

                // 30. ASICS Metaspeed Sky Paris
                buildEntry(
                    productId = "asics_metaspeed_sky_paris_1013a123",
                    name = "ASICS Metaspeed Sky Paris",
                    brandId = "asics",
                    categoryId = "running",
                    description = "Chiến mã marathon thế hệ mới nặng chỉ ~183g, sở hữu lớp bọt FF TURBO PLUS phản hồi năng lượng vượt trội và tấm carbon dài tối ưu sải bước.",
                    basePrice = 6490000.0,
                    salePrice = 5790000.0,
                    gender = "UNISEX",
                    purpose = "Đua marathon đỉnh cao, tối ưu tốc độ bước sải dài",
                    material = "MOTION WRAP 2.0 siêu nhẹ thoáng khí",
                    weightKg = 0.183,
                    cushioning = "FF TURBO PLUS + Tấm Carbon toàn phần",
                    terrain = "Đường đua Marathon",
                    rating = 5.0,
                    reviewCount = 64,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "metaspeed_red",
                            color = "Đỏ Cam Sunrise",
                            imageUrl = imgMetaspeedRed,
                            skuCode = "1013A123-600",
                            price = 5790000.0,
                            sizeStockAndSold = listOf(
                                Triple("40", 5, 22),
                                Triple("41", 7, 36),
                                Triple("42", 5, 28),
                                Triple("43", 3, 14)
                            )
                        ),
                        ColorwaySpec(
                            keyPrefix = "metaspeed_blue",
                            color = "Xanh Băng Đỏ",
                            imageUrl = imgMetaspeedBlue,
                            skuCode = "1013A123-400",
                            price = 5790000.0,
                            sizeStockAndSold = listOf(
                                Triple("40", 4, 14),
                                Triple("41", 5, 20)
                            )
                        )
                    ),
                    now = now
                ),

                // 31. ASICS Gel-Cumulus 26
                buildEntry(
                    productId = "asics_gel_cumulus_26_1011b792",
                    name = "ASICS Gel-Cumulus 26",
                    brandId = "asics",
                    categoryId = "running",
                    description = "Giày chạy bộ trung tính êm mượt và linh hoạt hơn Nimbus, lý tưởng cho người mới bắt đầu chạy 5km - 15km hàng ngày với trọng lượng nhẹ hơn.",
                    basePrice = 3590000.0,
                    salePrice = 2990000.0,
                    gender = "UNISEX",
                    purpose = "Chạy bộ hàng ngày nhẹ nhàng cho người mới và bán chuyên",
                    material = "Lưới Engineered Mesh thoáng mát",
                    weightKg = 0.253,
                    cushioning = "PureGEL + FF BLAST PLUS nhẹ êm",
                    terrain = "Đường nhựa",
                    rating = 4.7,
                    reviewCount = 118,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "cumulus26_black",
                            color = "Đen Xanh Neon",
                            imageUrl = imgCumulus26Black,
                            skuCode = "1011B792-001",
                            price = 2990000.0,
                            sizeStockAndSold = listOf(
                                Triple("39", 5, 42),
                                Triple("40", 7, 68),
                                Triple("41", 9, 95),
                                Triple("42", 6, 55)
                            )
                        )
                    ),
                    now = now
                ),

                // --- NEW BALANCE (+4) ---
                // 32. New Balance 550
                buildEntry(
                    productId = "nb_550_white_green_bb550wt1",
                    name = "New Balance 550",
                    brandId = "newbalance",
                    categoryId = "lifestyle",
                    description = "Huyền thoại bóng rổ năm 1989 hồi sinh mạnh mẽ trong làng thời trang đường phố, nổi bật thân da đục lỗ cao cấp và logo N dập nổi vintage.",
                    basePrice = 3295000.0,
                    salePrice = 2690000.0,
                    gender = "UNISEX",
                    purpose = "Đi học, đi chơi, phối đồ phong cách preppy và streetwear",
                    material = "Da bò mịn + Chi tiết da lộn mũi",
                    weightKg = 0.435,
                    cushioning = "Lót OrthoLite + Đế cao su cổ điển",
                    terrain = "Đường phố",
                    rating = 4.8,
                    reviewCount = 470,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "nb550_green",
                            color = "Trắng Xanh Lá",
                            imageUrl = imgNb550Green,
                            skuCode = "BB550WT1",
                            price = 2690000.0,
                            sizeStockAndSold = listOf(
                                Triple("37", 4, 140),
                                Triple("38", 6, 180),
                                Triple("39", 7, 210),
                                Triple("40", 9, 280),
                                Triple("41", 10, 320),
                                Triple("42", 6, 190),
                                Triple("43", 3, 85)
                            )
                        ),
                        ColorwaySpec(
                            keyPrefix = "nb550_grey",
                            color = "Trắng Xám",
                            imageUrl = imgNb550Grey,
                            skuCode = "BB550PB1",
                            price = 2690000.0,
                            sizeStockAndSold = listOf(
                                Triple("39", 5, 95),
                                Triple("40", 6, 120),
                                Triple("41", 7, 140)
                            )
                        )
                    ),
                    now = now
                ),

                // 33. New Balance 2002R
                buildEntry(
                    productId = "nb_2002r_protection_m2002rda",
                    name = "New Balance 2002R",
                    brandId = "newbalance",
                    categoryId = "lifestyle",
                    description = "Siêu phẩm thuộc bộ sưu tập Protection Pack với các mảng da lộn cắt thô phá cách, kết hợp đế ABZORB và công nghệ giảm chấn N-ergy êm chân cả ngày.",
                    basePrice = 3995000.0,
                    salePrice = 3390000.0,
                    gender = "UNISEX",
                    purpose = "Sneaker dad-shoe cao cấp, đi chơi, du lịch đi bộ nhiều",
                    material = "Da lộn xù Suede cao cấp + Lưới Mesh",
                    weightKg = 0.365,
                    cushioning = "ABZORB + N-ergy giảm sốc gót chân",
                    terrain = "Đô thị (City)",
                    rating = 4.9,
                    reviewCount = 390,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "nb2002_rain",
                            color = "Xám Rain Cloud",
                            imageUrl = imgNb2002rRain,
                            skuCode = "M2002RDA",
                            price = 3390000.0,
                            sizeStockAndSold = listOf(
                                Triple("39", 5, 130),
                                Triple("40", 8, 210),
                                Triple("41", 9, 240),
                                Triple("42", 6, 170),
                                Triple("43", 3, 75)
                            )
                        ),
                        ColorwaySpec(
                            keyPrefix = "nb2002_steel",
                            color = "Xám Thép",
                            imageUrl = imgNb2002rSteel,
                            skuCode = "M2002RST",
                            price = 3390000.0,
                            sizeStockAndSold = listOf(
                                Triple("40", 5, 80),
                                Triple("41", 6, 110)
                            )
                        ),
                        ColorwaySpec(
                            keyPrefix = "nb2002_cream",
                            color = "Kem Cổ Điển",
                            imageUrl = imgNb2002rCream,
                            skuCode = "M2002RSA",
                            price = 3390000.0,
                            sizeStockAndSold = listOf(
                                Triple("39", 4, 65),
                                Triple("40", 5, 90)
                            )
                        )
                    ),
                    now = now
                ),

                // 34. New Balance 9060
                buildEntry(
                    productId = "nb_9060_sea_salt_u9060eca",
                    name = "New Balance 9060",
                    brandId = "newbalance",
                    categoryId = "lifestyle",
                    description = "Thiết kế chunky tương lai lấy cảm hứng từ dòng 99X huyền thoại và thẩm mỹ Y2K, mang bộ đệm kép ABZORB + SBS dày dặn hack dáng cực đỉnh.",
                    basePrice = 4295000.0,
                    salePrice = 3590000.0,
                    gender = "UNISEX",
                    purpose = "Thời trang streetwear cá tính, tăng chiều cao tự nhiên, siêu êm",
                    material = "Da lộn Nubuck + Lưới thoáng khí",
                    weightKg = 0.425,
                    cushioning = "Đế kép ABZORB và SBS dày êm",
                    terrain = "Đường phố",
                    rating = 4.9,
                    reviewCount = 310,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "nb9060_cream",
                            color = "Trắng Kem",
                            imageUrl = imgNb9060Cream,
                            skuCode = "U9060ECA",
                            price = 3590000.0,
                            sizeStockAndSold = listOf(
                                Triple("37", 4, 80),
                                Triple("38", 6, 120),
                                Triple("39", 7, 145),
                                Triple("40", 8, 175),
                                Triple("41", 7, 155),
                                Triple("42", 4, 90)
                            )
                        ),
                        ColorwaySpec(
                            keyPrefix = "nb9060_grey",
                            color = "Xám Khói",
                            imageUrl = imgNb9060Grey,
                            skuCode = "U9060GRY",
                            price = 3590000.0,
                            sizeStockAndSold = listOf(
                                Triple("40", 5, 75),
                                Triple("41", 6, 95)
                            )
                        )
                    ),
                    now = now
                ),

                // 35. New Balance FuelCell Rebel v4
                buildEntry(
                    productId = "nb_fuelcell_rebel_v4_mfcxlb4",
                    name = "New Balance FuelCell Rebel v4",
                    brandId = "newbalance",
                    categoryId = "running",
                    description = "Mẫu giày chạy tempo siêu nhẹ thế hệ 4 không cần đĩa carbon, sử dụng hợp chất bọt PEBA pha EVA FuelCell nảy mượt mà cho mọi buổi tập tốc độ.",
                    basePrice = 3895000.0,
                    salePrice = 3290000.0,
                    gender = "UNISEX",
                    purpose = "Chạy tempo, chạy biến tốc, tập luyện tốc độ hàng ngày",
                    material = "FantomFit siêu nhẹ ôm chân",
                    weightKg = 0.212,
                    cushioning = "Bọt FuelCell PEBA siêu nhẹ đàn hồi",
                    terrain = "Đường nhựa (Road)",
                    rating = 4.8,
                    reviewCount = 86,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "rebel4_black",
                            color = "Đen Tím Than",
                            imageUrl = imgNbRebel4Black,
                            skuCode = "MFCXLB4",
                            price = 3290000.0,
                            sizeStockAndSold = listOf(
                                Triple("40", 6, 38),
                                Triple("41", 8, 56),
                                Triple("42", 7, 42),
                                Triple("43", 4, 22)
                            )
                        )
                    ),
                    now = now
                ),

                // --- CONVERSE (+3) ---
                // 36. Converse Run Star Hike High
                buildEntry(
                    productId = "converse_run_star_hike_166800c",
                    name = "Converse Run Star Hike High",
                    brandId = "converse",
                    categoryId = "lifestyle",
                    description = "Mẫu sneaker cổ cao phá cách với đế platform đúc dày và mặt đế cao su răng cưa hai màu độc đáo, giúp tăng chiều cao ấn tượng mà vẫn cực nhẹ êm.",
                    basePrice = 2700000.0,
                    salePrice = 2190000.0,
                    gender = "WOMEN",
                    purpose = "Tăng chiều cao tự nhiên, phối đồ cá tính, đi chơi, dạo phố",
                    material = "Vải Canvas hữu cơ cao cấp",
                    weightKg = 0.480,
                    cushioning = "Lót SmartFOAM + Đế EVA siêu nhẹ",
                    terrain = "Đường phố",
                    rating = 4.8,
                    reviewCount = 530,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "rshike_black",
                            color = "Đen Trắng",
                            imageUrl = imgRunStarHikeBlack,
                            skuCode = "166800C",
                            price = 2190000.0,
                            sizeStockAndSold = listOf(
                                Triple("36", 6, 210),
                                Triple("37", 9, 310),
                                Triple("38", 10, 340),
                                Triple("39", 7, 220),
                                Triple("40", 4, 110)
                            )
                        ),
                        ColorwaySpec(
                            keyPrefix = "rshike_white",
                            color = "Trắng Tinh",
                            imageUrl = imgRunStarHikeWhite,
                            skuCode = "166799C",
                            price = 2190000.0,
                            sizeStockAndSold = listOf(
                                Triple("37", 5, 130),
                                Triple("38", 6, 160),
                                Triple("41", 3, 60)
                            )
                        )
                    ),
                    now = now
                ),

                // 37. Converse All Star Lift
                buildEntry(
                    productId = "converse_all_star_lift_560250c",
                    name = "Converse All Star Lift",
                    brandId = "converse",
                    categoryId = "lifestyle",
                    description = "Biến tấu thanh lịch từ mẫu giày cổ thấp kinh điển kết hợp đế platform 2 tầng hack dáng khéo léo, dễ phối váy, quần jeans ống rộng hay đồ học sinh.",
                    basePrice = 2100000.0,
                    salePrice = 1750000.0,
                    gender = "WOMEN",
                    purpose = "Học sinh, sinh viên, nữ đi làm/đi chơi tôn dáng",
                    material = "Vải Canvas thoáng mát dễ vệ sinh",
                    weightKg = 0.390,
                    cushioning = "Lót EVA êm ái + Đế Platform đúp",
                    terrain = "Đô thị",
                    rating = 4.7,
                    reviewCount = 415,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "lift_black",
                            color = "Đen Đế Trắng",
                            imageUrl = imgAllStarLiftBlack,
                            skuCode = "560250C",
                            price = 1750000.0,
                            sizeStockAndSold = listOf(
                                Triple("36", 8, 190),
                                Triple("37", 10, 260),
                                Triple("38", 9, 230),
                                Triple("39", 6, 150)
                            )
                        ),
                        ColorwaySpec(
                            keyPrefix = "lift_white",
                            color = "Trắng Đế Độn",
                            imageUrl = imgAllStarLiftWhite,
                            skuCode = "560251C",
                            price = 1750000.0,
                            sizeStockAndSold = listOf(
                                Triple("36", 6, 140),
                                Triple("37", 8, 190),
                                Triple("40", 4, 80)
                            )
                        )
                    ),
                    now = now
                ),

                // 38. Converse Run Star Legacy CX
                buildEntry(
                    productId = "converse_run_star_legacy_a00869c",
                    name = "Converse Run Star Legacy CX",
                    brandId = "converse",
                    categoryId = "lifestyle",
                    description = "Thế hệ nâng cấp nhẹ và êm vượt trội của dòng Run Star với đế giữa bọt CX Foam mềm dẻo, lưỡi gà có cánh chống trượt và phong cách góc cạnh đậm chất tương lai.",
                    basePrice = 2900000.0,
                    salePrice = 2390000.0,
                    gender = "UNISEX",
                    purpose = "Streetwear hiện đại, đi chơi, di chuyển nhiều giờ không đau chân",
                    material = "Canvas 12oz cao cấp + Lót CX",
                    weightKg = 0.440,
                    cushioning = "Đế giữa và lót bọt CX Foam đàn hồi",
                    terrain = "Đường phố",
                    rating = 4.8,
                    reviewCount = 92,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "rsleg_black",
                            color = "Đen Trắng",
                            imageUrl = imgRunStarLegacyBlack,
                            skuCode = "A00869C",
                            price = 2390000.0,
                            sizeStockAndSold = listOf(
                                Triple("37", 4, 24),
                                Triple("38", 6, 38),
                                Triple("39", 6, 42),
                                Triple("40", 5, 36),
                                Triple("41", 4, 28)
                            )
                        )
                    ),
                    now = now
                ),

                // --- PUMA (+6) ---
                // 39. Puma Suede Classic XXI
                buildEntry(
                    productId = "puma_suede_classic_xxi_374915",
                    name = "Puma Suede Classic XXI",
                    brandId = "puma",
                    categoryId = "lifestyle",
                    description = "Biểu tượng văn hóa hip-hop và trượt ván từ năm 1968, sở hữu toàn bộ thân da lộn mềm mịn, dải Formstrip tương phản và đế lót êm hơn ở thế hệ XXI.",
                    basePrice = 2199000.0,
                    salePrice = 1590000.0,
                    gender = "UNISEX",
                    purpose = "Đi học, trượt ván, phong cách retro tiết kiệm chi phí",
                    material = "Da lộn Suede mềm cao cấp",
                    weightKg = 0.355,
                    cushioning = "Lót SoftFoam+ dày êm",
                    terrain = "Đường phố",
                    rating = 4.7,
                    reviewCount = 385,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "suede_black",
                            color = "Đen Trắng",
                            imageUrl = imgPumaSuedeBlack,
                            skuCode = "374915-01",
                            price = 1590000.0,
                            sizeStockAndSold = listOf(
                                Triple("38", 5, 160),
                                Triple("39", 8, 220),
                                Triple("40", 11, 310),
                                Triple("41", 10, 290),
                                Triple("42", 6, 180)
                            )
                        ),
                        ColorwaySpec(
                            keyPrefix = "suede_red",
                            color = "Đỏ Trắng",
                            imageUrl = imgPumaSuedeRed,
                            skuCode = "374915-02",
                            price = 1590000.0,
                            sizeStockAndSold = listOf(
                                Triple("39", 4, 70),
                                Triple("40", 5, 95)
                            )
                        )
                    ),
                    now = now
                ),

                // 40. Puma Palermo
                buildEntry(
                    productId = "puma_palermo_396463",
                    name = "Puma Palermo",
                    brandId = "puma",
                    categoryId = "lifestyle",
                    description = "Mẫu giày terrace bóng đá Ý cổ điển thập niên 80 tái xuất ấn tượng với mũi chữ T đặc trưng, nhãn dệt chữ vàng kim và đế cao su gum thời thượng.",
                    basePrice = 2499000.0,
                    salePrice = 1990000.0,
                    gender = "UNISEX",
                    purpose = "Thời trang Terrace retro, phối đồ nổi bật dạo phố",
                    material = "Da lộn + Phủ da mịn",
                    weightKg = 0.325,
                    cushioning = "Đế cao su Gum truyền thống",
                    terrain = "Đô thị",
                    rating = 4.8,
                    reviewCount = 84,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "palermo_red",
                            color = "Đỏ Vàng Đế Gum",
                            imageUrl = imgPumaPalermoRed,
                            skuCode = "396463-01",
                            price = 1990000.0,
                            sizeStockAndSold = listOf(
                                Triple("36", 4, 24),
                                Triple("37", 6, 36),
                                Triple("38", 6, 40),
                                Triple("39", 5, 34),
                                Triple("40", 4, 28),
                                Triple("41", 3, 18)
                            )
                        )
                    ),
                    now = now
                ),

                // 41. Puma Velocity Nitro 3
                buildEntry(
                    productId = "puma_velocity_nitro_3_377748",
                    name = "Puma Velocity Nitro 3",
                    brandId = "puma",
                    categoryId = "running",
                    description = "Giày chạy bộ hàng ngày toàn diện bậc nhất trong phân khúc tầm trung, tích hợp bọt NITRO Foam nảy êm và đế cao su PUMAGRIP bám ướt số 1 thị trường.",
                    basePrice = 3399000.0,
                    salePrice = 2590000.0,
                    gender = "UNISEX",
                    purpose = "Chạy bộ hàng ngày mọi thời tiết, bám đường ướt xuất sắc",
                    material = "Lưới kỹ thuật PWRTAPE gia cố thân",
                    weightKg = 0.264,
                    cushioning = "NITRO Foam + Đế PUMAGRIP bám mọi mặt đường",
                    terrain = "Đường nhựa ướt/khô",
                    rating = 4.8,
                    reviewCount = 152,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "vel3_black",
                            color = "Đen Bạc",
                            imageUrl = imgPumaVelocity3Black,
                            skuCode = "377748-01",
                            price = 2590000.0,
                            sizeStockAndSold = listOf(
                                Triple("40", 7, 85),
                                Triple("41", 10, 125),
                                Triple("42", 8, 95),
                                Triple("43", 4, 45)
                            )
                        ),
                        ColorwaySpec(
                            keyPrefix = "vel3_navy",
                            color = "Xanh Navy Neon",
                            imageUrl = imgPumaVelocity3Navy,
                            skuCode = "377748-02",
                            price = 2590000.0,
                            sizeStockAndSold = listOf(
                                Triple("40", 5, 55),
                                Triple("41", 7, 75)
                            )
                        )
                    ),
                    now = now
                ),

                // 42. Puma MB.03 LaMelo Ball
                buildEntry(
                    productId = "puma_mb_03_lamelo_379235",
                    name = "Puma MB.03 LaMelo Ball",
                    brandId = "puma",
                    categoryId = "basketball",
                    description = "Mẫu giày bóng rổ thứ 3 của LaMelo Ball với họa tiết vết cào 3D cá tính, đệm NITRO Infused giảm chấn gót khi tiếp đất và độ bám sân gỗ siêu dính.",
                    basePrice = 3699000.0,
                    salePrice = 2990000.0,
                    gender = "MEN",
                    purpose = "Bóng rổ chuyên nghiệp, lối chơi hoa mỹ tốc độ",
                    material = "Lưới Monomesh đa lớp gia cố TPU",
                    weightKg = 0.398,
                    cushioning = "NITRO Infused Foam + Đế cao su chống trượt",
                    terrain = "Sân bóng rổ (Indoor)",
                    rating = 4.8,
                    reviewCount = 136,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "mb03_grey",
                            color = "Trắng Xám Chanh",
                            imageUrl = imgPumaMb03Grey,
                            skuCode = "379235-01",
                            price = 2990000.0,
                            sizeStockAndSold = listOf(
                                Triple("40", 5, 52),
                                Triple("41", 7, 78),
                                Triple("42", 6, 65),
                                Triple("43", 4, 38),
                                Triple("44", 2, 18)
                            )
                        ),
                        ColorwaySpec(
                            keyPrefix = "mb03_toxic",
                            color = "Đa Sắc Toxic",
                            imageUrl = imgPumaMb03Toxic,
                            skuCode = "379330-01",
                            price = 2990000.0,
                            sizeStockAndSold = listOf(
                                Triple("41", 5, 45),
                                Triple("42", 4, 35)
                            )
                        )
                    ),
                    now = now
                ),

                // 43. Puma Fuse 2.0
                buildEntry(
                    productId = "puma_fuse_2_training_376151",
                    name = "Puma Fuse 2.0",
                    brandId = "puma",
                    categoryId = "training",
                    description = "Giày tập gym & CrossFit đế bệt có rãnh PUMAGRIP siêu bám sàn, khung kẹp gót TPU ổn định trọng tâm khi gánh tạ và mũi rộng thoải mái xòe ngón chân.",
                    basePrice = 2899000.0,
                    salePrice = 2190000.0,
                    gender = "UNISEX",
                    purpose = "Tập tạ phòng gym, đẩy tạ nặng, bài tập ổn định cổ chân",
                    material = "Vải dệt siêu bền + Bọc leo dây hông",
                    weightKg = 0.320,
                    cushioning = "Đế phẳng độ nén cao + Cao su PUMAGRIP",
                    terrain = "Phòng Gym (Indoor Floor)",
                    rating = 4.7,
                    reviewCount = 96,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "fuse2_grey",
                            color = "Đen Xám Cam",
                            imageUrl = imgPumaFuse2Grey,
                            skuCode = "376151-01",
                            price = 2190000.0,
                            sizeStockAndSold = listOf(
                                Triple("39", 4, 38),
                                Triple("40", 6, 55),
                                Triple("41", 8, 72),
                                Triple("42", 5, 45),
                                Triple("43", 3, 22)
                            )
                        ),
                        ColorwaySpec(
                            keyPrefix = "fuse2_red",
                            color = "Cam Đỏ Đen",
                            imageUrl = imgPumaFuse2Red,
                            skuCode = "376151-02",
                            price = 2190000.0,
                            sizeStockAndSold = listOf(
                                Triple("40", 4, 28),
                                Triple("41", 6, 40)
                            )
                        )
                    ),
                    now = now
                ),

                // 44. Puma PWR Nitro SQD
                buildEntry(
                    productId = "puma_pwr_nitro_sqd_378687",
                    name = "Puma PWR Nitro SQD",
                    brandId = "puma",
                    categoryId = "training",
                    description = "Giày tập luyện HIIT và sức mạnh thế hệ mới ứng dụng đệm NITRO SQD hai mật độ: phần lõi mềm giảm chấn bật nhảy, viền ngoài cứng khóa trụ vững vàng.",
                    basePrice = 3299000.0,
                    salePrice = 2490000.0,
                    gender = "MEN",
                    purpose = "Tập HIIT, nhảy hộp, nâng tạ và luyện thể lực đa bài",
                    material = "Lưới tổng hợp PWRTAPE hỗ trợ ôm mu chân",
                    weightKg = 0.335,
                    cushioning = "NITRO SQD hai mật độ + PUMAGRIP",
                    terrain = "Phòng Gym & Sân thể lực",
                    rating = 4.8,
                    reviewCount = 74,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "pwrnitro_black",
                            color = "Đen Vàng Kem",
                            imageUrl = imgPumaPwrNitroBlack,
                            skuCode = "378687-01",
                            price = 2490000.0,
                            sizeStockAndSold = listOf(
                                Triple("40", 5, 25),
                                Triple("41", 7, 42),
                                Triple("42", 6, 36),
                                Triple("43", 3, 18)
                            )
                        )
                    ),
                    now = now
                ),

                // --- REEBOK (+4 - BỔ SUNG ĐỦ THƯƠNG HIỆU THỨ 7) ---
                // 45. Reebok Club C 85 Vintage
                buildEntry(
                    productId = "reebok_club_c_85_vintage_gx3687",
                    name = "Reebok Club C 85 Vintage",
                    brandId = "reebok",
                    categoryId = "lifestyle",
                    description = "Huyền thoại sân tennis thập niên 80 với lớp da mềm dẻo như bơ, lớp lót vải terry cổ điển cực êm và gam màu kem vintage phối đồ nào cũng hợp.",
                    basePrice = 2390000.0,
                    salePrice = 1850000.0,
                    gender = "UNISEX",
                    purpose = "Sneaker tối giản cổ điển, đi học, đi làm hàng ngày",
                    material = "Da hạt mềm cao cấp + Lót vải Terry",
                    weightKg = 0.340,
                    cushioning = "Đế giữa EVA đúc nhẹ êm ái",
                    terrain = "Đô thị (City)",
                    rating = 4.9,
                    reviewCount = 410,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "clubc_vintage",
                            color = "Trắng Kem Xanh",
                            imageUrl = imgReebokClubCVintage,
                            skuCode = "GX3687",
                            price = 1850000.0,
                            sizeStockAndSold = listOf(
                                Triple("37", 5, 30),
                                Triple("38", 6, 38),
                                Triple("39", 7, 45),
                                Triple("40", 8, 52),
                                Triple("41", 8, 48),
                                Triple("42", 5, 28)
                            )
                        ),
                        ColorwaySpec(
                            keyPrefix = "clubc_white",
                            color = "Trắng Sáng Xanh",
                            imageUrl = imgReebokClubCWhite,
                            skuCode = "AR0456",
                            price = 1850000.0,
                            sizeStockAndSold = listOf(
                                Triple("39", 4, 22),
                                Triple("40", 5, 30)
                            )
                        )
                    ),
                    now = now
                ),

                // 46. Reebok Classic Leather
                buildEntry(
                    productId = "reebok_classic_leather_gy0952",
                    name = "Reebok Classic Leather",
                    brandId = "reebok",
                    categoryId = "lifestyle",
                    description = "Mẫu giày chạy bộ di sản từ năm 1983 nâng tầm thành sneaker đường phố vượt thời gian, nổi tiếng nhờ độ nhẹ, êm và lớp da bền bỉ dễ lau chùi.",
                    basePrice = 2290000.0,
                    salePrice = 1790000.0,
                    gender = "UNISEX",
                    purpose = "Đi bộ đường dài, đi học, đi làm thoải mái cả ngày",
                    material = "Da mềm cao cấp nguyên miếng",
                    weightKg = 0.315,
                    cushioning = "Đế giữa EVA giảm chấn + Đế ngoài gum bám tốt",
                    terrain = "Đường phố",
                    rating = 4.7,
                    reviewCount = 290,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "rclassic_white",
                            color = "Trắng Gót Kem",
                            imageUrl = imgReebokClassicWhite,
                            skuCode = "GY0952",
                            price = 1790000.0,
                            sizeStockAndSold = listOf(
                                Triple("38", 5, 90),
                                Triple("39", 6, 120),
                                Triple("40", 8, 160),
                                Triple("41", 8, 150),
                                Triple("42", 5, 85)
                            )
                        ),
                        ColorwaySpec(
                            keyPrefix = "rclassic_gum",
                            color = "Trắng Đế Gum",
                            imageUrl = imgReebokClassicGum,
                            skuCode = "49797",
                            price = 1790000.0,
                            sizeStockAndSold = listOf(
                                Triple("40", 5, 70),
                                Triple("41", 6, 85)
                            )
                        )
                    ),
                    now = now
                ),

                // 47. Reebok Question Mid
                buildEntry(
                    productId = "reebok_question_mid_gx0227",
                    name = "Reebok Question Mid",
                    brandId = "reebok",
                    categoryId = "basketball",
                    description = "Đôi giày bóng rổ đầu tay gắn liền tên tuổi Allen Iverson với thiết kế mũi da lộn xanh hoàng gia, bộ đệm tổ ong Hexalite lộ thiên và đế cao su bán trong suốt.",
                    basePrice = 3990000.0,
                    salePrice = 3190000.0,
                    gender = "MEN",
                    purpose = "Bóng rổ cổ trung bảo vệ cổ chân & sưu tầm retro",
                    material = "Da thật nguyên tấm + Mũi da lộn Suede",
                    weightKg = 0.450,
                    cushioning = "Tổ ong Hexalite Honeycomb Cushioning",
                    terrain = "Sân bóng rổ (Court)",
                    rating = 4.8,
                    reviewCount = 115,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "qmid_blue",
                            color = "Trắng Xanh Hoàng Gia",
                            imageUrl = imgReebokQuestionMid,
                            skuCode = "GX0227",
                            price = 3190000.0,
                            sizeStockAndSold = listOf(
                                Triple("40", 4, 48),
                                Triple("41", 6, 72),
                                Triple("42", 5, 60),
                                Triple("43", 3, 35),
                                Triple("44", 2, 15)
                            )
                        )
                    ),
                    now = now
                ),

                // 48. Reebok Pump Omni Zone II
                buildEntry(
                    productId = "reebok_pump_omni_zone_2_g57539",
                    name = "Reebok Pump Omni Zone II",
                    brandId = "reebok",
                    categoryId = "basketball",
                    description = "Biểu tượng bóng rổ thập niên 90 sở hữu nút bơm khí The Pump trứ danh trên lưỡi gà giúp tùy chỉnh độ ôm cổ chân kết hợp đệm tổ ong Hexalite.",
                    basePrice = 4190000.0,
                    salePrice = 3350000.0,
                    gender = "MEN",
                    purpose = "Bóng rổ cổ cao ôm chân tùy chỉnh & thời trang retro",
                    material = "Da cao cấp + Nút bơm khí The Pump",
                    weightKg = 0.460,
                    cushioning = "Hexalite gót chân + Công nghệ bơm khí The Pump",
                    terrain = "Sân bóng rổ & Đường phố",
                    rating = 4.7,
                    reviewCount = 78,
                    colorways = listOf(
                        ColorwaySpec(
                            keyPrefix = "pump_black",
                            color = "Đen Cam Trắng",
                            imageUrl = imgReebokPumpOmni,
                            skuCode = "G57539",
                            price = 3350000.0,
                            sizeStockAndSold = listOf(
                                Triple("40", 3, 35),
                                Triple("41", 5, 52),
                                Triple("42", 4, 40),
                                Triple("43", 2, 20)
                            )
                        )
                    ),
                    now = now
                )
            )
        }
    }

    private suspend fun isCurrentUserAdmin(): Boolean {
        val currentFirebaseUser = auth.currentUser ?: return false
        val cachedUser = UserSessionManager.currentUser.value
        if (cachedUser != null && cachedUser.userId == currentFirebaseUser.uid) {
            return cachedUser.role.equals("ADMIN", ignoreCase = true) &&
                !cachedUser.status.equals("BLOCKED", ignoreCase = true)
        }
        return try {
            val snap = db.collection("users").document(currentFirebaseUser.uid).get().await()
            val role = snap.getString("role") ?: "CUSTOMER"
            val status = snap.getString("status") ?: "ACTIVE"
            role.equals("ADMIN", ignoreCase = true) && !status.equals("BLOCKED", ignoreCase = true)
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Tự động kiểm tra và đồng bộ danh mục sản phẩm phong phú (48 mẫu giày, 7 hãng, 4 danh mục)
     * nếu Firestore chưa cập nhật lên phiên bản mới nhất hoặc còn thiếu mẫu.
     * Chỉ bổ sung phần còn thiếu (không ghi đè đơn hàng/tồn kho/đánh giá thực tế đang có).
     */
    suspend fun ensureRichCatalogSeeded(): Boolean = seedMutex.withLock {
        return@withLock try {
            val metaRef = db.collection("config").document("catalog")
            val metaSnap = metaRef.get().await()
            val currentVer = metaSnap.getLong("version")?.toInt() ?: 0

            val existingProductsCount = try {
                db.collection("products").get().await().size()
            } catch (_: Exception) { 0 }

            if (currentVer < CURRENT_CATALOG_VERSION || existingProductsCount < EXPECTED_CATALOG_COUNT) {
                if (!isCurrentUserAdmin()) {
                    Log.d(TAG, "Bỏ qua seed catalog vì tài khoản hiện tại chưa đăng nhập hoặc không phải ADMIN.")
                    return@withLock false
                }
                Log.d(TAG, "Đang đồng bộ danh mục lên Firestore (v$currentVer -> v$CURRENT_CATALOG_VERSION, hiện có $existingProductsCount/$EXPECTED_CATALOG_COUNT mẫu)...")
                val report = seedCatalogInternal(forceOverwrite = false)
                if (report.success) {
                    Log.d(TAG, "Đồng bộ catalog v$CURRENT_CATALOG_VERSION thành công: +${report.addedProducts} mẫu mới!")
                }
                report.success
            } else {
                true
            }
        } catch (e: Exception) {
            Log.w(TAG, "Kiểm tra version catalog thất bại (${e.message}), bỏ qua tự động seed.")
            false
        }
    }

    suspend fun seedMockDataToFirestore(forceOverwrite: Boolean = false): Boolean {
        return seedCatalogWithReport(forceOverwrite = forceOverwrite).success
    }

    /**
     * Bơm đầy đủ 7 thương hiệu, 4 danh mục, 11 voucher và 48 mẫu giày + biến thể lên Firestore.
     * Khi `forceOverwrite = false`, chỉ tạo mới các document còn thiếu để không làm mất dữ liệu tồn kho/lượt dùng thật.
     */
    suspend fun seedCatalogWithReport(forceOverwrite: Boolean = false): CatalogSeedReport = seedMutex.withLock {
        return@withLock seedCatalogInternal(forceOverwrite = forceOverwrite)
    }

    private suspend fun seedCatalogInternal(forceOverwrite: Boolean): CatalogSeedReport {
        if (!isCurrentUserAdmin()) {
            Log.w(TAG, "Từ chối seedCatalogWithReport(): chỉ ADMIN mới được phép ghi catalog.")
            return CatalogSeedReport(
                success = false,
                message = "Chỉ tài khoản ADMIN mới có quyền đồng bộ dữ liệu mẫu."
            )
        }
        return try {
            val now = Timestamp.now()
            val oneMonthLater = Timestamp(Date(System.currentTimeMillis() + 30L * 24 * 3600 * 1000))
            val twoMonthsLater = Timestamp(Date(System.currentTimeMillis() + 60L * 24 * 3600 * 1000))
            val yesterday = Timestamp(Date(System.currentTimeMillis() - 24L * 3600 * 1000))
            val oneMonthAgo = Timestamp(Date(System.currentTimeMillis() - 30L * 24 * 3600 * 1000))

            // 1. BRANDS (7 thương hiệu chính hãng)
            val brands = listOf(
                Brand(
                    brandId = "nike",
                    name = "Nike",
                    logoUrl = "https://raw.githubusercontent.com/Ke-huy-diet-1234/solesense-assets/main/Logo_NIKE.svg",
                    description = "Thương hiệu thể thao số 1 thế giới với khẩu hiệu Just Do It",
                    status = "ACTIVE",
                    createdAt = now,
                    updatedAt = now
                ),
                Brand(
                    brandId = "adidas",
                    name = "Adidas",
                    logoUrl = "https://raw.githubusercontent.com/Ke-huy-diet-1234/solesense-assets/main/Adidas_Logo.svg",
                    description = "Thương hiệu 3 sọc kinh điển từ nước Đức - Impossible Is Nothing",
                    status = "ACTIVE",
                    createdAt = now,
                    updatedAt = now
                ),
                Brand(
                    brandId = "asics",
                    name = "Asics",
                    logoUrl = "https://raw.githubusercontent.com/Ke-huy-diet-1234/solesense-assets/main/Asics_Logo.svg",
                    description = "Chuyên gia giày chạy bộ Nhật Bản - Sound Mind, Sound Body",
                    status = "ACTIVE",
                    createdAt = now,
                    updatedAt = now
                ),
                Brand(
                    brandId = "newbalance",
                    name = "New Balance",
                    logoUrl = "https://raw.githubusercontent.com/Ke-huy-diet-1234/solesense-assets/main/New_Balance_Logo.svg",
                    description = "Thương hiệu giày chạy và lifestyle đậm chất retro cổ điển nước Mỹ",
                    status = "ACTIVE",
                    createdAt = now,
                    updatedAt = now
                ),
                Brand(
                    brandId = "converse",
                    name = "Converse",
                    logoUrl = "https://raw.githubusercontent.com/Ke-huy-diet-1234/solesense-assets/main/Converse_Logo.svg",
                    description = "Biểu tượng văn hóa đại chúng với dòng giày Chuck Taylor All Star",
                    status = "ACTIVE",
                    createdAt = now,
                    updatedAt = now
                ),
                Brand(
                    brandId = "puma",
                    name = "Puma",
                    logoUrl = "https://raw.githubusercontent.com/Ke-huy-diet-1234/solesense-assets/main/Puma_Logo.svg",
                    description = "Thời trang thể thao đường phố tốc độ - Forever Faster",
                    status = "ACTIVE",
                    createdAt = now,
                    updatedAt = now
                ),
                Brand(
                    brandId = "reebok",
                    name = "Reebok",
                    logoUrl = "https://raw.githubusercontent.com/Ke-huy-diet-1234/solesense-assets/main/Reebok_Logo.svg",
                    description = "Thương hiệu giày tập luyện, bóng rổ cổ điển và sneaker kinh điển",
                    status = "ACTIVE",
                    createdAt = now,
                    updatedAt = now
                )
            )

            // 2. CATEGORIES (4 danh mục chính)
            val categories = listOf(
                Category(
                    categoryId = "running",
                    name = "Giày Chạy Bộ",
                    imageUrl = "https://static.nike.com/a/images/t_PDP_1728_v1/f_auto,q_auto:eco/887859e5-9b50-4c19-a9bb-733f55f88cb2/AIR+ZOOM+PEGASUS+41.png",
                    description = "Giày chạy bộ êm ái, bứt tốc và bảo vệ khớp gối tối ưu",
                    status = "ACTIVE",
                    createdAt = now,
                    updatedAt = now
                ),
                Category(
                    categoryId = "lifestyle",
                    name = "Giày Thời Trang",
                    imageUrl = "https://assets.adidas.com/images/h_840,f_auto,q_auto,fl_lossy,c_fill,g_auto/3bbecbdf584e40398446a8bf0117cf62_9366/Samba_OG_Shoes_White_B75806_01_standard.jpg",
                    description = "Sneaker đi học, đi chơi, phối đồ streetwear phong cách",
                    status = "ACTIVE",
                    createdAt = now,
                    updatedAt = now
                ),
                Category(
                    categoryId = "basketball",
                    name = "Giày Bóng Rổ",
                    imageUrl = "https://images.unsplash.com/photo-1542291026-7eec264c27ff?auto=format&fit=crop&w=900&q=85",
                    description = "Giày bóng rổ bật nảy, bảo vệ cổ chân, bám sân chống trượt",
                    status = "ACTIVE",
                    createdAt = now,
                    updatedAt = now
                ),
                Category(
                    categoryId = "training",
                    name = "Giày Tập Luyện",
                    imageUrl = "https://images.footlocker.com/is/image/EBFL2/Z2617001_a1?wid=700&hei=700&fmt=png-alpha",
                    description = "Giày tập gym, cross-training, đế bằng ổn định trọng tâm",
                    status = "ACTIVE",
                    createdAt = now,
                    updatedAt = now
                )
            )

            // 3. VOUCHERS (11 voucher hợp lệ + test trạng thái)
            val vouchers = listOf(
                Voucher(
                    voucherId = "vc_sole200",
                    code = "SOLE200",
                    name = "Khuyến mãi SoleSense 200K",
                    description = "Giảm trực tiếp 200.000₫ cho đơn từ 1.000.000₫",
                    discountType = "FIXED",
                    discountValue = 200000.0,
                    maxDiscountAmount = null,
                    minOrderValue = 1000000.0,
                    scope = "ALL",
                    targetAudience = "ALL",
                    usageLimit = 100,
                    usedCount = 15,
                    reservedCount = 0,
                    perUserLimit = 1,
                    startAt = now,
                    endAt = oneMonthLater,
                    isEnabled = true
                ),
                Voucher(
                    voucherId = "vc_sole10",
                    code = "SOLE10",
                    name = "Ưu đãi thành viên 10%",
                    description = "Giảm 10% tối đa 300.000₫ cho đơn từ 1.000.000₫",
                    discountType = "PERCENT",
                    discountValue = 10.0,
                    maxDiscountAmount = 300000.0,
                    minOrderValue = 1000000.0,
                    scope = "ALL",
                    targetAudience = "ALL",
                    usageLimit = 150,
                    usedCount = 18,
                    reservedCount = 0,
                    perUserLimit = 1,
                    startAt = now,
                    endAt = oneMonthLater,
                    isEnabled = true
                ),
                Voucher(
                    voucherId = "vc_freeship",
                    code = "FREESHIP",
                    name = "Miễn phí vận chuyển",
                    description = "Miễn phí vận chuyển toàn quốc (giảm 30.000₫)",
                    discountType = "FREE_SHIPPING",
                    discountValue = 30000.0,
                    maxDiscountAmount = 30000.0,
                    minOrderValue = 200000.0,
                    scope = "ALL",
                    targetAudience = "ALL",
                    usageLimit = 500,
                    usedCount = 65,
                    reservedCount = 0,
                    perUserLimit = 2,
                    startAt = now,
                    endAt = oneMonthLater,
                    isEnabled = true
                ),
                Voucher(
                    voucherId = "vc_running15",
                    code = "RUNNING15",
                    name = "Voucher Giày chạy bộ 15%",
                    description = "Giảm 15% tối đa 500.000₫ cho giày chạy bộ",
                    discountType = "PERCENT",
                    discountValue = 15.0,
                    maxDiscountAmount = 500000.0,
                    minOrderValue = 500000.0,
                    scope = "CATEGORY",
                    applicableCategoryIds = listOf("running"),
                    targetAudience = "ALL",
                    usageLimit = 80,
                    usedCount = 12,
                    reservedCount = 0,
                    perUserLimit = 1,
                    startAt = now,
                    endAt = oneMonthLater,
                    isEnabled = true
                ),
                Voucher(
                    voucherId = "vc_welcome50",
                    code = "WELCOME50",
                    name = "Chào bạn mới 50K",
                    description = "Giảm 50.000₫ cho khách hàng mới mua lần đầu",
                    discountType = "FIXED",
                    discountValue = 50000.0,
                    maxDiscountAmount = null,
                    minOrderValue = 300000.0,
                    scope = "ALL",
                    targetAudience = "NEW_CUSTOMER",
                    usageLimit = 200,
                    usedCount = 5,
                    reservedCount = 0,
                    perUserLimit = 1,
                    startAt = now,
                    endAt = oneMonthLater,
                    isEnabled = true
                ),
                Voucher(
                    voucherId = "vc_expired2025",
                    code = "EXPIRED2025",
                    name = "Khuyến mãi đã hết hạn",
                    description = "Giảm 500.000₫ cho đơn từ 1.000.000₫ (Đã hết hạn hôm qua)",
                    discountType = "FIXED",
                    discountValue = 500000.0,
                    maxDiscountAmount = null,
                    minOrderValue = 1000000.0,
                    scope = "ALL",
                    targetAudience = "ALL",
                    usageLimit = 100,
                    usedCount = 88,
                    reservedCount = 0,
                    perUserLimit = 1,
                    startAt = oneMonthAgo,
                    endAt = yesterday,
                    isEnabled = true
                ),
                Voucher(
                    voucherId = "vc_hethan50k",
                    code = "HETHAN50K",
                    name = "Tri ân cuối tuần (Hết hạn)",
                    description = "Giảm 50.000₫ cho mọi đơn hàng (Hết hạn)",
                    discountType = "FIXED",
                    discountValue = 50000.0,
                    maxDiscountAmount = null,
                    minOrderValue = 200000.0,
                    scope = "ALL",
                    targetAudience = "ALL",
                    usageLimit = 100,
                    usedCount = 50,
                    reservedCount = 0,
                    perUserLimit = 1,
                    startAt = oneMonthAgo,
                    endAt = yesterday,
                    isEnabled = true
                ),
                Voucher(
                    voucherId = "vc_newyear2027",
                    code = "NEWYEAR2027",
                    name = "Khuyến mãi Năm Mới 2027",
                    description = "Giảm 300.000₫ cho đơn từ 2 triệu (Chưa bắt đầu)",
                    discountType = "FIXED",
                    discountValue = 300000.0,
                    maxDiscountAmount = null,
                    minOrderValue = 2000000.0,
                    scope = "ALL",
                    targetAudience = "ALL",
                    usageLimit = 100,
                    usedCount = 0,
                    reservedCount = 0,
                    perUserLimit = 1,
                    startAt = oneMonthLater,
                    endAt = twoMonthsLater,
                    isEnabled = true
                ),
                Voucher(
                    voucherId = "vc_soldout99",
                    code = "SOLDOUT99",
                    name = "Flash Sale 100K Chớp Nhoáng",
                    description = "Giảm 100.000₫ (Đã hết 50/50 lượt sử dụng)",
                    discountType = "FIXED",
                    discountValue = 100000.0,
                    maxDiscountAmount = null,
                    minOrderValue = 500000.0,
                    scope = "ALL",
                    targetAudience = "ALL",
                    usageLimit = 50,
                    usedCount = 50,
                    reservedCount = 0,
                    perUserLimit = 1,
                    startAt = now,
                    endAt = oneMonthLater,
                    isEnabled = true
                ),
                Voucher(
                    voucherId = "vc_vip1trieu",
                    code = "VIP1TRIEU",
                    name = "Vip Diamond Giảm 1 Triệu",
                    description = "Giảm 1.000.000₫ cho đơn hàng tối thiểu từ 10.000.000₫",
                    discountType = "FIXED",
                    discountValue = 1000000.0,
                    maxDiscountAmount = null,
                    minOrderValue = 10000000.0,
                    scope = "ALL",
                    targetAudience = "ALL",
                    usageLimit = 20,
                    usedCount = 2,
                    reservedCount = 0,
                    perUserLimit = 1,
                    startAt = now,
                    endAt = oneMonthLater,
                    isEnabled = true
                ),
                Voucher(
                    voucherId = "vc_voucher_tat",
                    code = "VOUCHER_TAT",
                    name = "Voucher tạm ngưng áp dụng",
                    description = "Giảm 50.000₫ - Admin đã tắt",
                    discountType = "FIXED",
                    discountValue = 50000.0,
                    maxDiscountAmount = null,
                    minOrderValue = 100000.0,
                    scope = "ALL",
                    targetAudience = "ALL",
                    usageLimit = 100,
                    usedCount = 0,
                    reservedCount = 0,
                    perUserLimit = 1,
                    startAt = now,
                    endAt = oneMonthLater,
                    isEnabled = false
                )
            )

            // Đọc tập ID hiện có để chỉ tạo mới phần còn thiếu khi forceOverwrite = false
            val existingBrandIds = if (forceOverwrite) emptySet() else {
                db.collection("brands").get().await().documents.map { it.id }.toSet()
            }
            val existingCategoryIds = if (forceOverwrite) emptySet() else {
                db.collection("categories").get().await().documents.map { it.id }.toSet()
            }
            val existingVoucherIds = if (forceOverwrite) emptySet() else {
                db.collection("vouchers").get().await().documents.map { it.id }.toSet()
            }

            val batchMeta = db.batch()
            var metaWrites = 0
            brands.filter { forceOverwrite || it.brandId !in existingBrandIds }.forEach { brand ->
                batchMeta.set(db.collection("brands").document(brand.brandId), brand)
                metaWrites++
            }
            categories.filter { forceOverwrite || it.categoryId !in existingCategoryIds }.forEach { category ->
                batchMeta.set(db.collection("categories").document(category.categoryId), category)
                metaWrites++
            }
            vouchers.filter { forceOverwrite || it.voucherId !in existingVoucherIds }.forEach { voucher ->
                batchMeta.set(db.collection("vouchers").document(voucher.voucherId), voucher)
                metaWrites++
            }
            if (metaWrites > 0) {
                batchMeta.commit().await()
                Log.d(TAG, "Đã đồng bộ $metaWrites bản ghi Brands / Categories / Vouchers còn thiếu.")
            }

            // 4. PRODUCTS & VARIANTS (48 mẫu giày chính hãng)
            seedAllProductsAndVariants(now, forceOverwrite)
        } catch (e: Exception) {
            Log.e(TAG, "Lỗi khi nạp dữ liệu: ${e.message}", e)
            CatalogSeedReport(
                success = false,
                message = e.localizedMessage ?: "Lỗi nạp dữ liệu lên Firestore"
            )
        }
    }

    private suspend fun seedAllProductsAndVariants(
        now: Timestamp,
        forceOverwrite: Boolean
    ): CatalogSeedReport {
        val catalogData = buildRichCatalogEntries(now)
        val existingProductIds = if (forceOverwrite) emptySet() else {
            db.collection("products").get().await().documents.map { it.id }.toSet()
        }

        val toWriteFull = mutableListOf<Pair<Product, List<Variant>>>()
        val toRepairVariantsOnly = mutableListOf<Pair<Product, List<Variant>>>()
        var skippedCount = 0

        for (entry in catalogData) {
            val productId = entry.first.productId
            if (forceOverwrite || productId !in existingProductIds) {
                toWriteFull.add(entry)
            } else {
                val hasVariant = !db.collection("products")
                    .document(productId)
                    .collection("variants")
                    .limit(1)
                    .get()
                    .await()
                    .isEmpty
                if (hasVariant) {
                    skippedCount++
                } else {
                    toRepairVariantsOnly.add(entry)
                }
            }
        }

        // Ghi thành từng batch nhỏ (tối đa 3 sản phẩm / ~25 writes mỗi batch để đảm bảo an toàn Firestore)
        toWriteFull.chunked(3).forEachIndexed { chunkIdx, chunk ->
            val batch = db.batch()
            for ((product, variants) in chunk) {
                val productRef = db.collection("products").document(product.productId)
                batch.set(productRef, product)
                for (variant in variants) {
                    batch.set(productRef.collection("variants").document(variant.variantId), variant)
                }
            }
            batch.commit().await()
            Log.d(TAG, "Đã nạp nhóm sản phẩm mới ${chunkIdx + 1} (${chunk.size} mẫu)")
        }

        toRepairVariantsOnly.chunked(3).forEach { chunk ->
            val batch = db.batch()
            for ((product, variants) in chunk) {
                val productRef = db.collection("products").document(product.productId)
                for (variant in variants) {
                    batch.set(productRef.collection("variants").document(variant.variantId), variant)
                }
            }
            batch.commit().await()
        }

        val metaSnap = mapOf(
            "version" to CURRENT_CATALOG_VERSION,
            "catalogCount" to catalogData.size,
            "updatedAt" to now
        )
        db.collection("config").document("catalog").set(metaSnap).await()

        val msg = when {
            toWriteFull.isNotEmpty() ->
                "Đã đổ thêm ${toWriteFull.size} mẫu giày mới lên Firestore (Tổng danh mục chuẩn: ${catalogData.size} mẫu)!"
            toRepairVariantsOnly.isNotEmpty() ->
                "Đã bổ sung biến thể cho ${toRepairVariantsOnly.size} mẫu giày còn thiếu!"
            else ->
                "Kho đã có đủ toàn bộ ${catalogData.size} mẫu giày chuẩn mới nhất!"
        }
        Log.d(TAG, msg)
        return CatalogSeedReport(
            success = true,
            addedProducts = toWriteFull.size,
            repairedVariantProducts = toRepairVariantsOnly.size,
            skippedExistingProducts = skippedCount,
            totalCatalogProducts = catalogData.size,
            message = msg
        )
    }
}
