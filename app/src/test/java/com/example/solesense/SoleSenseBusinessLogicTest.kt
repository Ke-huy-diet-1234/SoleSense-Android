package com.example.solesense

import com.example.solesense.model.catalog.Product
import com.example.solesense.model.catalog.ProductBadge
import com.example.solesense.model.order.OrderItem
import com.example.solesense.model.order.Voucher
import com.example.solesense.model.support.Notification
import com.example.solesense.model.support.NotificationCampaign
import com.example.solesense.model.user.Address
import com.example.solesense.push.FcmTokenManager
import com.example.solesense.push.PushNotificationHelper
import com.example.solesense.repository.VoucherScopeRules
import com.example.solesense.ui.checkout.CheckoutSessionHolder
import com.example.solesense.utils.CampaignEligibilityRules
import com.example.solesense.utils.DatabaseSeeder
import com.example.solesense.utils.removeVietnameseAccents
import com.example.solesense.utils.toProductModel
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

/**
 * Bộ kiểm thử đơn vị (Unit Test) kiểm chứng tính đúng đắn của các quy tắc nghiệp vụ cốt lõi:
 * 1. Vòng đời trạng thái và công thức tính chiết khấu Voucher (FIXED, PERCENT, FREE_SHIPPING, giới hạn trần, giữ chỗ QR).
 * 2. Ánh xạ sản phẩm (ProductMapper), tính phần trăm giảm giá, phân loại nhãn (Badge) và chuẩn hóa tiếng Việt không dấu.
 * 3. Chuẩn hóa hiển thị địa chỉ nhận hàng đa dòng / đơn dòng chống trùng lặp.
 * 4. Quản lý phiên thanh toán tạm (CheckoutSessionHolder) khi xoay màn hình và khi đăng xuất / hoàn tất đơn.
 */
class SoleSenseBusinessLogicTest {

    // =========================================================================
    // 1. KIỂM THỬ NGHIỆP VỤ VOUCHER & CHIẾT KHẤU
    // =========================================================================

    @Test
    fun voucher_calculateStatus_returnsDisabledWhenNotEnabled() {
        val now = System.currentTimeMillis()
        val voucher = Voucher(
            voucherId = "v1",
            code = "SOLE200",
            isEnabled = false,
            startAt = Timestamp(Date(now - 60_000)),
            endAt = Timestamp(Date(now + 60_000)),
            usageLimit = 100,
            usedCount = 10
        )
        assertEquals("DISABLED", voucher.calculateStatus())
        assertFalse(voucher.isCurrentlyActive())
    }

    @Test
    fun voucher_calculateStatus_returnsScheduledWhenStartAtInFuture() {
        val now = System.currentTimeMillis()
        val voucher = Voucher(
            voucherId = "v2",
            code = "FUTURE50",
            isEnabled = true,
            startAt = Timestamp(Date(now + 3_600_000)),
            endAt = Timestamp(Date(now + 7_200_000))
        )
        assertEquals("SCHEDULED", voucher.calculateStatus())
    }

    @Test
    fun voucher_calculateStatus_returnsExpiredWhenEndAtInPast() {
        val now = System.currentTimeMillis()
        val voucher = Voucher(
            voucherId = "v3",
            code = "PAST50",
            isEnabled = true,
            startAt = Timestamp(Date(now - 7_200_000)),
            endAt = Timestamp(Date(now - 3_600_000))
        )
        assertEquals("EXPIRED", voucher.calculateStatus())
    }

    @Test
    fun voucher_calculateStatus_returnsExhaustedWhenUsedPlusReservedReachesLimit() {
        val now = System.currentTimeMillis()
        // Tổng giới hạn 10 lượt: đã dùng 8 lượt + đang giữ chỗ QR 2 lượt = 10 -> EXHAUSTED
        val voucher = Voucher(
            voucherId = "v4",
            code = "QRHOLD",
            isEnabled = true,
            startAt = Timestamp(Date(now - 60_000)),
            endAt = Timestamp(Date(now + 3_600_000)),
            usageLimit = 10,
            usedCount = 8,
            reservedCount = 2
        )
        assertEquals("EXHAUSTED", voucher.calculateStatus())
    }

    @Test
    fun voucher_calculateDiscountAmount_fixedAndPercentAndFreeShipping() {
        // 1. FIXED: Giảm cố định 200.000đ nhưng không vượt quá giá trị đơn hàng
        val fixedVoucher = Voucher(discountType = "FIXED", discountValue = 200_000.0)
        assertEquals(200_000.0, fixedVoucher.calculateDiscountAmount(1_500_000.0), 0.01)
        assertEquals(120_000.0, fixedVoucher.calculateDiscountAmount(120_000.0), 0.01)
        assertEquals(0.0, fixedVoucher.calculateDiscountAmount(0.0), 0.01)

        // 2. PERCENT có trần maxDiscountAmount = 300.000đ
        val percentVoucher = Voucher(
            discountType = "PERCENT",
            discountValue = 10.0,
            maxDiscountAmount = 300_000.0
        )
        // 10% của 2.000.000đ = 200.000đ (dưới trần 300.000đ)
        assertEquals(200_000.0, percentVoucher.calculateDiscountAmount(2_000_000.0), 0.01)
        // 10% của 4.500.000đ = 450.000đ -> bị chặn ở trần 300.000đ
        assertEquals(300_000.0, percentVoucher.calculateDiscountAmount(4_500_000.0), 0.01)

        // 3. FREE_SHIPPING
        val freeShipVoucher = Voucher(discountType = "FREE_SHIPPING", discountValue = 30_000.0)
        assertEquals(30_000.0, freeShipVoucher.calculateDiscountAmount(500_000.0), 0.01)
    }

    // =========================================================================
    // 2. KIỂM THỬ PRODUCT MAPPER & TÌM KIẾM TIẾNG VIỆT KHÔNG DẤU
    // =========================================================================

    @Test
    fun productMapper_mapsPricesBadgesAndOutOfStockAccurately() {
        val lowStockProduct = Product(
            productId = "p1",
            name = "Nike Pegasus 41",
            brandId = "nike",
            categoryId = "running",
            basePrice = 3_800_000.0,
            salePrice = 3_200_000.0,
            totalStockQuantity = 5,
            totalSoldCount = 900,
            status = "ACTIVE"
        )
        val model1 = lowStockProduct.toProductModel()
        assertEquals(3_200_000L, model1.currentPrice)
        assertEquals(3_800_000L, model1.originalPrice)
        assertEquals(15, model1.discountPercent)
        // Tồn kho 5 (1..18) ưu tiên cảnh báo LOW_STOCK
        assertEquals(ProductBadge.LOW_STOCK, model1.badge)
        assertFalse(model1.isOutOfStock)

        val outOfStockProduct = lowStockProduct.copy(
            totalStockQuantity = 0,
            status = "OUT_OF_STOCK"
        )
        val model2 = outOfStockProduct.toProductModel()
        assertTrue(model2.isOutOfStock)
    }

    @Test
    fun removeVietnameseAccents_stripsDiacriticsCorrectly() {
        val raw = "Giày chạy bộ Đen Trắng Đặc Biệt"
        assertEquals("Giay chay bo Den Trang Dac Biet", raw.removeVietnameseAccents())
    }

    // =========================================================================
    // 3. KIỂM THỬ ĐỊNH DẠNG ĐỊA CHỈ GIAO HÀNG
    // =========================================================================

    @Test
    fun address_toMultiLineAddress_preventsDuplicateSuffix() {
        val addr = Address(
            addressId = "a1",
            receiverName = "Tu Minh",
            phone = "0987654321",
            ward = "Xã Đông Anh",
            province = "Thành phố Hà Nội",
            detail = "Số nhà 83, Thôn Lại Đà"
        )
        assertEquals("Xã Đông Anh, Thành phố Hà Nội", addr.provinceAndWardText())
        assertEquals("Số nhà 83, Thôn Lại Đà\nXã Đông Anh, Thành phố Hà Nội", addr.toMultiLineAddress())
        assertEquals("Số nhà 83, Thôn Lại Đà, Xã Đông Anh, Thành phố Hà Nội", addr.toFullSingleLineAddress())
    }

    // =========================================================================
    // 4. KIỂM THỬ QUẢN LÝ PHIÊN CHECKOUT & THÔNG BÁO
    // =========================================================================

    @Test
    fun checkoutSessionHolder_preservesItemsUntilExplicitClear() {
        CheckoutSessionHolder.clearSession()
        assertTrue(CheckoutSessionHolder.consumeItems().isEmpty())

        val item = OrderItem(
            itemId = "item_1",
            productId = "prod_1",
            variantId = "var_1",
            productName = "Adidas Ultraboost 5",
            unitPrice = 2_450_000.0,
            quantity = 2,
            subtotal = 4_900_000.0
        )
        CheckoutSessionHolder.setDirectBuyItem(item)

        // Lần đọc 1 và lần đọc 2 (khi xoay màn hình) đều giữ nguyên danh sách
        assertEquals(1, CheckoutSessionHolder.consumeItems().size)
        assertEquals(1, CheckoutSessionHolder.consumeItems().size)

        // Sau khi clearSession (đặt đơn xong hoặc đăng xuất) thì danh sách trống
        CheckoutSessionHolder.clearSession()
        assertTrue(CheckoutSessionHolder.consumeItems().isEmpty())
    }

    @Test
    fun notification_displayContent_fallsBackToLegacyBody() {
        val notifWithBodyOnly = Notification(
            notificationId = "n1",
            title = "Thông báo hệ thống",
            content = "",
            body = "Nội dung từ trường body cũ"
        )
        assertEquals("Nội dung từ trường body cũ", notifWithBodyOnly.displayContent())
    }

    // =========================================================================
    // 5. KIỂM THỬ THÔNG BÁO MÀN HÌNH FCM CHO 3 TÁC NHÂN (USER / SUPPORT / ADMIN)
    // =========================================================================

    @Test
    fun fcmTokenManager_topicForRole_mapsAllThreeActorsCorrectly() {
        assertEquals(FcmTokenManager.TOPIC_ROLE_ADMIN, FcmTokenManager.topicForRole("ADMIN"))
        assertEquals(FcmTokenManager.TOPIC_ROLE_ADMIN, FcmTokenManager.topicForRole("admin"))
        assertEquals(FcmTokenManager.TOPIC_ROLE_SUPPORT, FcmTokenManager.topicForRole("SUPPORT"))
        assertEquals(FcmTokenManager.TOPIC_ALL_CUSTOMERS, FcmTokenManager.topicForRole("CUSTOMER"))
        assertEquals(FcmTokenManager.TOPIC_ALL_CUSTOMERS, FcmTokenManager.topicForRole(""))
    }

    @Test
    fun pushNotificationHelper_resolveChannelId_mapsAllThreeActorsCorrectly() {
        // USER channels
        assertEquals(PushNotificationHelper.CHANNEL_ORDERS, PushNotificationHelper.resolveChannelId("ORDER", "CUSTOMER"))
        assertEquals(PushNotificationHelper.CHANNEL_ORDERS, PushNotificationHelper.resolveChannelId("PAYMENT", "CUSTOMER"))
        assertEquals(PushNotificationHelper.CHANNEL_CHAT, PushNotificationHelper.resolveChannelId("CHAT", "CUSTOMER"))
        assertEquals(PushNotificationHelper.CHANNEL_PROMOTIONS, PushNotificationHelper.resolveChannelId("PROMOTION", "CUSTOMER"))

        // SUPPORT channels
        assertEquals(PushNotificationHelper.CHANNEL_SUPPORT_QUEUE, PushNotificationHelper.resolveChannelId("SUPPORT_WAITING", "SUPPORT"))
        assertEquals(PushNotificationHelper.CHANNEL_SUPPORT_CHAT, PushNotificationHelper.resolveChannelId("SUPPORT_CHAT", "SUPPORT"))

        // ADMIN channels
        assertEquals(PushNotificationHelper.CHANNEL_ADMIN_ORDERS, PushNotificationHelper.resolveChannelId("ADMIN_ORDER", "ADMIN"))
        assertEquals(PushNotificationHelper.CHANNEL_ADMIN_ALERTS, PushNotificationHelper.resolveChannelId("ADMIN_PRODUCT", "ADMIN"))
    }

    @Test
    fun pushNotificationHelper_buildDeepLinkRoute_mapsAllThreeActorsCorrectly() {
        // USER deep-links
        assertEquals("my_orders?orderId=ord_123", PushNotificationHelper.buildDeepLinkRoute("CUSTOMER", "ORDER", "ord_123"))
        assertEquals("product_detail/p_001", PushNotificationHelper.buildDeepLinkRoute("CUSTOMER", "PRODUCT_REVIEW", "p_001"))
        assertEquals("chat", PushNotificationHelper.buildDeepLinkRoute("CUSTOMER", "CHAT", "chat_u1"))
        assertEquals("explore", PushNotificationHelper.buildDeepLinkRoute("CUSTOMER", "PROMOTION", "camp_1"))

        // SUPPORT deep-links
        assertEquals("support_waiting", PushNotificationHelper.buildDeepLinkRoute("SUPPORT", "SUPPORT_WAITING", "req_1"))
        assertEquals("support_assigned", PushNotificationHelper.buildDeepLinkRoute("SUPPORT", "SUPPORT_CHAT", "req_1"))
        assertEquals("support_ops_returns", PushNotificationHelper.buildDeepLinkRoute("SUPPORT", "RETURN_REQUEST", "ord_1"))

        // ADMIN deep-links
        assertEquals("admin_order", PushNotificationHelper.buildDeepLinkRoute("ADMIN", "ADMIN_ORDER", "ord_1"))
        assertEquals("admin_product", PushNotificationHelper.buildDeepLinkRoute("ADMIN", "ADMIN_PRODUCT", "p_1"))
        assertEquals("admin_voucher", PushNotificationHelper.buildDeepLinkRoute("ADMIN", "ADMIN_VOUCHER", "v_1"))
        assertEquals("admin_ops_returns", PushNotificationHelper.buildDeepLinkRoute("ADMIN", "RETURN_REQUEST", "ord_1"))
    }

    // =========================================================================
    // 6. KIỂM THỬ VOUCHER SCOPE (CATEGORY/BRAND/PRODUCT), APPLICABLE SUBTOTAL & FREE_SHIPPING CAP (A4)
    // =========================================================================

    @Test
    fun voucherScopeRules_running15CategoryScope_matchesActualProductCategoryIdAndCalculatesScopedDiscount() {
        val running15 = Voucher(
            voucherId = "vc_running15",
            code = "RUNNING15",
            discountType = "PERCENT",
            discountValue = 15.0,
            maxDiscountAmount = 500_000.0,
            minOrderValue = 500_000.0,
            scope = "CATEGORY",
            applicableCategoryIds = listOf("running")
        )
        val productsById = mapOf(
            "nike_pegasus_41_fd2722_102" to Product(
                productId = "nike_pegasus_41_fd2722_102",
                name = "Nike Pegasus 41",
                brandId = "nike",
                categoryId = "running"
            ),
            "puma_deviate_nitro_2_376807" to Product(
                productId = "puma_deviate_nitro_2_376807",
                name = "Puma Deviate Nitro 2",
                brandId = "puma",
                categoryId = "running"
            ),
            "adidas_samba_og_b75806" to Product(
                productId = "adidas_samba_og_b75806",
                name = "Adidas Samba OG",
                brandId = "adidas",
                categoryId = "lifestyle"
            )
        )

        val pegasusItem = OrderItem(
            itemId = "i1",
            productId = "nike_pegasus_41_fd2722_102",
            productName = "Nike Pegasus 41",
            unitPrice = 3_200_000.0,
            quantity = 1
        )
        val sambaItem = OrderItem(
            itemId = "i2",
            productId = "adidas_samba_og_b75806",
            productName = "Adidas Samba OG",
            unitPrice = 2_700_000.0,
            quantity = 1
        )
        val mixedCart = listOf(pegasusItem, sambaItem)

        // Dù productId không chứa chuỗi "running", Pegasus vẫn khớp nhờ Product.categoryId == "running"
        val applicableItems = VoucherScopeRules.getApplicableItems(mixedCart, running15, productsById)
        assertEquals(1, applicableItems.size)
        assertEquals("nike_pegasus_41_fd2722_102", applicableItems.first().productId)

        // applicableSubtotal chỉ tính 3.200.000đ (không cộng Samba 2.700.000đ)
        val applicableSubtotal = VoucherScopeRules.calculateApplicableSubtotal(mixedCart, running15, productsById)
        assertEquals(3_200_000.0, applicableSubtotal, 0.01)

        // 15% của 3.200.000đ = 480.000đ (không bị tính nhầm trên tổng giỏ 5.900.000đ thành trần 500.000đ)
        assertEquals(480_000.0, running15.calculateDiscountAmount(applicableSubtotal), 0.01)

        // Kiểm tra ngưỡng minOrderValue phải xét theo applicableSubtotal (400k < 500k), không xét tổng giỏ (3.1M)
        val cheapRunningItem = pegasusItem.copy(productId = "puma_deviate_nitro_2_376807", unitPrice = 400_000.0)
        val lowScopeSubtotal = VoucherScopeRules.calculateApplicableSubtotal(listOf(cheapRunningItem, sambaItem), running15, productsById)
        assertEquals(400_000.0, lowScopeSubtotal, 0.01)
        assertTrue(lowScopeSubtotal < running15.minOrderValue)
    }

    @Test
    fun voucherScopeRules_brandAndProductScopes_matchExactCatalogMetadata() {
        val brandVoucher = Voucher(
            voucherId = "vc_nike",
            scope = "BRAND",
            applicableBrandIds = listOf("nike")
        )
        val productVoucher = Voucher(
            voucherId = "vc_prod",
            scope = "PRODUCT",
            applicableProductIds = listOf("custom_prod_01")
        )
        val productsById = mapOf(
            "custom_prod_01" to Product(productId = "custom_prod_01", brandId = "nike", categoryId = "running"),
            "nike_named_adidas" to Product(productId = "nike_named_adidas", brandId = "adidas", categoryId = "lifestyle")
        )

        val nikeItem = OrderItem(itemId = "1", productId = "custom_prod_01", unitPrice = 1_500_000.0, quantity = 1)
        val nonNikeItem = OrderItem(itemId = "2", productId = "nike_named_adidas", unitPrice = 2_000_000.0, quantity = 1)
        val items = listOf(nikeItem, nonNikeItem)

        val brandMatched = VoucherScopeRules.getApplicableItems(items, brandVoucher, productsById)
        assertEquals(listOf("custom_prod_01"), brandMatched.map { it.productId })
        assertEquals(1_500_000.0, VoucherScopeRules.calculateApplicableSubtotal(items, brandVoucher, productsById), 0.01)

        val prodMatched = VoucherScopeRules.getApplicableItems(items, productVoucher, productsById)
        assertEquals(listOf("custom_prod_01"), prodMatched.map { it.productId })
    }

    @Test
    fun voucher_freeShipping_capsDiscountAtActualShippingFee() {
        val freeShip50k = Voucher(
            discountType = "FREE_SHIPPING",
            discountValue = 50_000.0
        )
        // Phí ship tiêu chuẩn 30.000đ -> chỉ được giảm tối đa 30.000đ (không trừ lẹm vào tiền giày)
        assertEquals(30_000.0, freeShip50k.calculateDiscountAmount(1_000_000.0, shippingFee = 30_000.0), 0.01)
        // Phí ship hỏa tốc 60.000đ -> giảm đủ mức voucher 50.000đ
        assertEquals(50_000.0, freeShip50k.calculateDiscountAmount(1_000_000.0, shippingFee = 60_000.0), 0.01)
        // Phí ship 0đ -> giảm 0đ
        assertEquals(0.0, freeShip50k.calculateDiscountAmount(1_000_000.0, shippingFee = 0.0), 0.01)
    }

    // =========================================================================
    // 5. KIỂM THỬ TOÀN VẸN DANH MỤC 48 MẪU GIÀY SEEDER
    // =========================================================================

    @Test
    fun richCatalogSeeder_hasAll48ShoesAcrossAll7BrandsAnd4CategoriesWithValidTotals() {
        val now = Timestamp(Date())
        val entries = DatabaseSeeder.buildRichCatalogEntries(now)

        assertEquals(DatabaseSeeder.EXPECTED_CATALOG_COUNT, entries.size)
        assertEquals(48, entries.size)

        val productIds = entries.map { it.first.productId }
        assertEquals("productId không được trùng lặp", productIds.size, productIds.distinct().size)

        val officialBrands = setOf("nike", "adidas", "asics", "newbalance", "converse", "puma", "reebok")
        val officialCategories = setOf("running", "lifestyle", "basketball", "training")

        assertEquals(officialBrands, entries.map { it.first.brandId }.toSet())
        assertEquals(officialCategories, entries.map { it.first.categoryId }.toSet())

        val allVariantIds = mutableSetOf<String>()
        val allSkus = mutableSetOf<String>()
        entries.forEach { (product, variants) ->
            assertTrue("${product.productId} phải có biến thể", variants.isNotEmpty())
            assertTrue("${product.productId} phải có ít nhất 1 ảnh https", product.imageUrls.isNotEmpty() && product.imageUrls.all { it.startsWith("https://") })
            val effectivePrice = product.salePrice ?: product.basePrice
            assertTrue("${product.productId} giá bán phải <= 7.000.000đ (trần Explore)", effectivePrice in 500_000.0..7_000_000.0)
            assertEquals("totalStockQuantity của ${product.productId} phải khớp tổng variant.stock", variants.sumOf { it.stock }, product.totalStockQuantity)

            variants.forEach { v ->
                assertTrue("variantId trùng: ${v.variantId}", allVariantIds.add(v.variantId))
                assertTrue("sku trùng: ${v.sku}", allSkus.add(v.sku))
                assertTrue("Ảnh variant phải hợp lệ https", v.imageUrls.isNotEmpty() && v.imageUrls.all { it.startsWith("https://") })
            }

            // Kiểm tra ProductMapper searchKeywords hỗ trợ tìm kiếm không dấu
            val uiModel = product.toProductModel()
            assertTrue(uiModel.searchKeywords.contains(product.brandId))
        }
    }

    // =========================================================================
    // 6. KIỂM THỬ QUY TẮC CHIẾN DỊCH THÔNG BÁO (KHÔNG GỬI TIN CŨ CHO KHÁCH MỚI & XÓA CHIẾN DỊCH)
    // =========================================================================

    @Test
    fun campaignEligibility_blocksOldCampaignsSentBeforeUserRegistration_andFiltersNewCustomerTarget() {
        val campaignSentAt = 1_700_000_000_000L
        val olderUserRegisteredAt = campaignSentAt - 86_400_000L // Đăng ký TRƯỚC chiến dịch 1 ngày
        val newerUserRegisteredAt = campaignSentAt + 60_000L     // Đăng ký SAU chiến dịch 1 phút

        // 1. Tài khoản mới đăng ký SAU khi chiến dịch đã phát hành -> KHÔNG nhận cả ALL lẫn NEW_CUSTOMER cũ
        assertFalse(
            CampaignEligibilityRules.isCampaignEligibleForUser(
                status = "SENT",
                targetType = "ALL",
                campaignTimeMillis = campaignSentAt,
                userCreatedAtMillis = newerUserRegisteredAt,
                isNewCustomer = true
            )
        )
        assertFalse(
            CampaignEligibilityRules.isCampaignEligibleForUser(
                status = "SENT",
                targetType = "NEW_CUSTOMER",
                campaignTimeMillis = campaignSentAt,
                userCreatedAtMillis = newerUserRegisteredAt,
                isNewCustomer = true
            )
        )

        // 2. Tài khoản đăng ký TRƯỚC chiến dịch: ALL nhận bình thường; NEW_CUSTOMER chỉ nhận khi chưa có đơn
        assertTrue(
            CampaignEligibilityRules.isCampaignEligibleForUser(
                status = "SENT",
                targetType = "ALL",
                campaignTimeMillis = campaignSentAt,
                userCreatedAtMillis = olderUserRegisteredAt,
                isNewCustomer = false
            )
        )
        assertTrue(
            CampaignEligibilityRules.isCampaignEligibleForUser(
                status = "SENT",
                targetType = "NEW_CUSTOMER",
                campaignTimeMillis = campaignSentAt,
                userCreatedAtMillis = olderUserRegisteredAt,
                isNewCustomer = true
            )
        )
        assertFalse(
            CampaignEligibilityRules.isCampaignEligibleForUser(
                status = "SENT",
                targetType = "NEW_CUSTOMER",
                campaignTimeMillis = campaignSentAt,
                userCreatedAtMillis = olderUserRegisteredAt,
                isNewCustomer = false
            )
        )
    }

    @Test
    fun campaignEligibility_hidesDeletedCampaignsImmediately_whilePreservingOrderNotifications() {
        val userRegisteredAt = 1_700_000_000_000L
        val activeCamp = NotificationCampaign(
            campaignId = "camp_active",
            status = "SENT",
            targetType = "ALL",
            createdAt = Timestamp(Date(userRegisteredAt + 10_000L)),
            sentAt = Timestamp(Date(userRegisteredAt + 10_000L))
        )
        val activeMap = mapOf("camp_active" to activeCamp)

        // Thông báo đơn hàng thông thường luôn giữ lại
        assertTrue(
            CampaignEligibilityRules.shouldKeepSyncedCampaignNotification(
                category = "ORDER_STATUS",
                referenceId = "order_123",
                activeSentCampaignsById = activeMap,
                userCreatedAtMillis = userRegisteredAt,
                isNewCustomer = false
            )
        )

        // Chiến dịch còn tồn tại và hợp lệ -> giữ lại
        assertTrue(
            CampaignEligibilityRules.shouldKeepSyncedCampaignNotification(
                category = "CAMPAIGN",
                referenceId = "camp_active",
                activeSentCampaignsById = activeMap,
                userCreatedAtMillis = userRegisteredAt,
                isNewCustomer = false
            )
        )

        // Chiến dịch đã bị Admin xóa (không có trong activeMap) -> tự động ẩn ngay
        assertFalse(
            CampaignEligibilityRules.shouldKeepSyncedCampaignNotification(
                category = "CAMPAIGN",
                referenceId = "camp_deleted_by_admin",
                activeSentCampaignsById = activeMap,
                userCreatedAtMillis = userRegisteredAt,
                isNewCustomer = true
            )
        )
    }
}
