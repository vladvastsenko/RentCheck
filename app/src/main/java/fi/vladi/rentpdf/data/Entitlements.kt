package fi.vladi.rentpdf.data

import fi.vladi.rentpdf.BuildConfig

enum class Plan { FREE, PERSONAL, PREMIUM }
enum class Feature { CORE, BASIC_PDF, BASIC_COMPARISON, SIGNING, EXTENDED_COMPARISON, BILINGUAL_PDF, TEMPLATES, DRIVE, BACKUPS, LEASE_BUILDER }

/** A grant is supplied by the billing boundary, never by editable app preferences.
 * The current prototype deliberately has no payment provider. */
data class Entitlement internal constructor(val plan: Plan, val unlockedPropertyId: String? = null) {
    init { require((plan == Plan.PERSONAL) == !unlockedPropertyId.isNullOrBlank()) }
    val premium: Boolean get() = plan == Plan.PREMIUM
    fun permits(feature: Feature, propertyId: String? = null): Boolean = when(feature) {
        Feature.CORE, Feature.BASIC_PDF, Feature.BASIC_COMPARISON, Feature.SIGNING -> true
        Feature.EXTENDED_COMPARISON, Feature.BILINGUAL_PDF -> premium || (plan == Plan.PERSONAL && propertyId == unlockedPropertyId)
        Feature.TEMPLATES, Feature.DRIVE, Feature.BACKUPS, Feature.LEASE_BUILDER -> premium
    }

    /** Null selection is a pre-existing install: choose its first property deterministically.
     * An explicit empty selection means the user archived the active property. */
    fun activeIds(propertyIds: List<String>, selection: String?): Set<String> = when(plan) {
        Plan.PREMIUM -> propertyIds.toSet()
        Plan.PERSONAL -> propertyIds.filter { it == unlockedPropertyId }.toSet()
        Plan.FREE -> {
            val active = selection ?: propertyIds.firstOrNull()
            propertyIds.filter { it == active }.toSet()
        }
    }
    fun canCreateProperty(propertyIds: List<String>, selection: String?): Boolean =
        premium || (plan == Plan.FREE && activeIds(propertyIds, selection).isEmpty())
    fun canStart(propertyId:String, propertyIds:List<String>, selection:String?):Boolean =
        propertyId in activeIds(propertyIds, selection)
    val adsEnabled: Boolean get() = false // Ads SDK and actual advertising remain disabled.
}

/** Future Play Billing integration will replace the free provider with verified grants.
 * The debug override is compile-time only, not a local entitlement flag. */
interface EntitlementProvider { fun current():Entitlement }
object PrototypeEntitlements : EntitlementProvider {
    override fun current() = if(BuildConfig.DEVELOPER_PREMIUM) Entitlement(Plan.PREMIUM) else Entitlement(Plan.FREE)
}
class PropertyLimitException : IllegalStateException("Active property limit")
object BillingPlan {
    const val PROPERTY_UNLOCK_EUR_CENTS = 499
    const val MONTHLY_EUR_CENTS = 299
    const val YEARLY_EUR_CENTS = 2499
    const val TRIAL_DAYS = 7
    const val PAYMENTS_ENABLED = false
}
