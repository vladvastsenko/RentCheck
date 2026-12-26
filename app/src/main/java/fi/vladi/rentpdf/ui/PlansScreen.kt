package fi.vladi.rentpdf.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import fi.vladi.rentpdf.R
import fi.vladi.rentpdf.data.*
import java.text.NumberFormat
import java.util.Currency

@Composable
fun PlansScreen(l:Labels,entitlement:Entitlement){
    fun price(cents:Int)=NumberFormat.getCurrencyInstance(l.context.resources.configuration.locales[0]).apply{
        currency=Currency.getInstance("EUR")
        minimumFractionDigits=2;maximumFractionDigits=2
    }.format(cents/100.0)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical=12.dp).testTag("plans-screen"),
        verticalArrangement=Arrangement.spacedBy(12.dp)){
        Text(l.s(R.string.plan_sign_free),style=MaterialTheme.typography.bodyMedium)
        PlanCard(l,l.s(R.string.plan_free),price(0),entitlement.plan==Plan.FREE,
            listOf(R.string.plan_one_property,R.string.plan_core,R.string.plan_basic_reports,R.string.plan_offline,R.string.plan_ads))
        PlanCard(l,l.s(R.string.plan_personal),price(BillingPlan.PROPERTY_UNLOCK_EUR_CENTS)+" · "+l.s(R.string.plan_once),
            entitlement.plan==Plan.PERSONAL,listOf(R.string.plan_one_property,R.string.plan_core,R.string.plan_offline,
                R.string.plan_advanced_reports,R.string.plan_no_ads))
        PlanCard(l,l.s(R.string.premium),
            price(BillingPlan.MONTHLY_EUR_CENTS)+" / "+l.s(R.string.plan_month)+" · "+price(BillingPlan.YEARLY_EUR_CENTS)+" / "+l.s(R.string.plan_year),
            entitlement.premium,listOf(R.string.plan_unlimited_properties,R.string.plan_core,R.string.plan_offline,
                R.string.plan_advanced_reports,R.string.plan_no_ads,R.string.plan_premium_tools,R.string.lease_agreement),
            l.s(R.string.plan_trial,BillingPlan.TRIAL_DAYS))
        Text(l.s(R.string.plan_payments_disabled),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
@Composable
private fun PlanCard(l:Labels,title:String,price:String,current:Boolean,features:List<Int>,extra:String?=null){
    OutlinedCard(Modifier.fillMaxWidth(),colors=CardDefaults.outlinedCardColors(containerColor=MaterialTheme.colorScheme.surface)){
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Text(title,style=MaterialTheme.typography.titleLarge,modifier=Modifier.weight(1f))
                if(current)Text(l.s(R.string.plan_current),color=MaterialTheme.colorScheme.primary,style=MaterialTheme.typography.labelLarge)
            }
            Text(price,style=MaterialTheme.typography.titleLarge,color=MaterialTheme.colorScheme.primary)
            extra?.let{Text(it,style=MaterialTheme.typography.labelLarge)}
            features.forEach{f->Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Icon(Icons.Default.Check,null,Modifier.size(18.dp),tint=MaterialTheme.colorScheme.primary)
                Text(l.s(f),style=MaterialTheme.typography.bodyMedium,modifier=Modifier.weight(1f))
            }}
        }
    }
}
