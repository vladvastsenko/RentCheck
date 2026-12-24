package fi.vladi.rentpdf.data

import fi.vladi.rentpdf.BuildConfig

/** No billing or ads SDK is connected. Debug entitlement cannot be set by preferences. */
enum class Feature { CORE, BASIC_PDF, EXTENDED_COMPARISON, BILINGUAL_PDF, TEMPLATES, DRIVE, BACKUPS }
data class Entitlement(val subscriptionActive: Boolean = false, val unlockedPropertyIds: Set<String> = emptySet()) {
    val premium: Boolean get() = BuildConfig.DEVELOPER_PREMIUM || subscriptionActive
    fun permits(feature: Feature, propertyId: String? = null): Boolean = when(feature) {
        Feature.CORE, Feature.BASIC_PDF -> true
        Feature.EXTENDED_COMPARISON, Feature.BILINGUAL_PDF, Feature.TEMPLATES -> premium || (propertyId != null && propertyId in unlockedPropertyIds)
        Feature.DRIVE, Feature.BACKUPS -> premium
    }
    val adsEnabled: Boolean get() = false
}
object BillingPlan {
    const val PROPERTY_UNLOCK_EUR_CENTS = 499
    const val MONTHLY_EUR_CENTS = 299
    const val YEARLY_EUR_CENTS = 2499
    const val TRIAL_DAYS = 7
}
