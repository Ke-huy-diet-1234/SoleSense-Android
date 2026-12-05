package com.example.solesense.utils

import com.example.solesense.model.support.NotificationCampaign

/**
 * Bộ quy tắc thuần Kotlin kiểm tra điều kiện hiển thị chiến dịch thông báo (`notification_campaigns`)
 * cho từng tài khoản khách hàng:
 * 1. Chỉ hiển thị chiến dịch ở trạng thái `SENT`.
 * 2. Không phát hồi tố chiến dịch cũ (đã gửi TRƯỚC thời điểm khách hàng đăng ký tài khoản).
 * 3. Nếu chiến dịch có `targetType == "NEW_CUSTOMER"`, chỉ áp dụng cho khách chưa từng có đơn hợp lệ.
 * 4. Tự động ẩn các bản ghi thông báo chiến dịch cũ nếu Admin đã xóa chiến dịch khỏi `notification_campaigns`.
 */
object CampaignEligibilityRules {

    fun isCampaignEligibleForUser(
        status: String,
        targetType: String,
        campaignTimeMillis: Long,
        userCreatedAtMillis: Long?,
        isNewCustomer: Boolean
    ): Boolean {
        if (!status.trim().equals("SENT", ignoreCase = true)) return false

        // Khách mới tạo tài khoản sau thời điểm chiến dịch phát hành sẽ không nhận lại thông báo cũ
        if (userCreatedAtMillis != null && userCreatedAtMillis > 0L && campaignTimeMillis < userCreatedAtMillis) {
            return false
        }

        return when (targetType.trim().uppercase()) {
            "NEW_CUSTOMER" -> isNewCustomer
            else -> true
        }
    }

    fun shouldKeepSyncedCampaignNotification(
        category: String,
        referenceId: String?,
        activeSentCampaignsById: Map<String, NotificationCampaign>,
        userCreatedAtMillis: Long?,
        isNewCustomer: Boolean
    ): Boolean {
        if (!category.trim().equals("CAMPAIGN", ignoreCase = true)) {
            return true
        }
        val campId = referenceId?.takeIf { it.isNotBlank() } ?: return false
        val campaign = activeSentCampaignsById[campId] ?: return false
        val campaignTimeMillis = (campaign.sentAt ?: campaign.createdAt).toDate().time
        return isCampaignEligibleForUser(
            status = campaign.status,
            targetType = campaign.targetType,
            campaignTimeMillis = campaignTimeMillis,
            userCreatedAtMillis = userCreatedAtMillis,
            isNewCustomer = isNewCustomer
        )
    }
}
