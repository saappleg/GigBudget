package com.steven.nightlybudget.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import android.content.Intent
import androidx.core.net.toUri
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.domain.BillingUiState
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Entitlements
import com.steven.nightlybudget.domain.PlanOffer
import com.steven.nightlybudget.domain.ProFeature
import com.steven.nightlybudget.domain.ProPlan
import com.steven.nightlybudget.domain.Tier
import java.time.Instant
import java.time.ZoneId
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R

/**
 * The storefront's state is the billing state from the Play gateway; the alias keeps the screen's
 * call site in the vocabulary of the options list.
 */
typealias ProStorefrontState = BillingUiState

/**
 * The Pro options list and the way to buy them.
 *
 * It shows what the driver has now (free, Pro, or a trial end), every Pro option, and the Play
 * plans with Play's own price once they load. Prices are never hard-coded: while the store is
 * loading or has no products, the card says so instead of showing a made-up figure. When Pro is
 * active the buy buttons are hidden; restoring purchases stays available.
 */
@Composable
fun ProStorefront(
    state: ProStorefrontState,
    entitlements: Entitlements,
    onBuy: (PlanOffer) -> Unit,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val now = System.currentTimeMillis()
    val trialActive = entitlements.trialEndsAtMillis > now
    val pro = entitlements.tier == Tier.PRO
    val busyPlan = (state as? BillingUiState.Ready)?.busyPlan
    val message = (state as? BillingUiState.Ready)?.message

    PanelCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = if (pro) stringResource(R.string.ui_prostorefront_title_pro)
                else stringResource(R.string.ui_prostorefront_title_free),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = when {
                    trialActive -> stringResource(
                        R.string.ui_prostorefront_trial_until,
                        trialEndLabel(entitlements.trialEndsAtMillis),
                    )
                    pro && entitlements.permanent.containsAll(com.steven.nightlybudget.domain.BillingEntitlements.LIFETIME_FEATURES) ->
                        stringResource(R.string.gigbudget_lifetime_active)
                    pro -> stringResource(R.string.ui_prostorefront_pro_active)
                    else -> stringResource(R.string.ui_prostorefront_free_plan)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (pro || trialActive) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )

            ProFeature.entries.forEach { feature ->
                val granted = entitlements.grants(feature, now)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(feature.title, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            feature.blurb,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = if (granted) stringResource(R.string.ui_prostorefront_included)
                        else stringResource(R.string.ui_prostorefront_pro_badge),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (granted) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))

            when (state) {
                is BillingUiState.Loading -> InlineLoading(
                    stringResource(R.string.ui_prostorefront_reading_plans),
                )
                is BillingUiState.NotConfigured -> StorefrontProblem(
                    stringResource(R.string.ui_prostorefront_not_configured), onRetry,
                )
                is BillingUiState.Unavailable -> StorefrontProblem(state.reason, onRetry)
                is BillingUiState.Error -> StorefrontProblem(state.message, onRetry)
                is BillingUiState.Ready -> {
                    if (!pro) {
                        state.plans.forEach { offer ->
                            PlanRow(
                                offer = offer,
                                enabled = state.busyPlan == null,
                                busy = state.busyPlan == offer.plan,
                                onBuy = { onBuy(offer) },
                            )
                        }
                    }
                }
            }

            if (message != null) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().semantics {
                        liveRegion = LiveRegionMode.Polite
                    },
                )
            }

            TextButton(onClick = {
                val url = "https://play.google.com/store/account/subscriptions?package=${context.packageName}"
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
                    .onFailure {
                        Toast.makeText(context, R.string.gigbudget_manage_failed, Toast.LENGTH_LONG).show()
                    }
            }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.gigbudget_manage_subscription))
            }

            TextButton(
                onClick = onRestore,
                enabled = state !is BillingUiState.Loading && busyPlan == null,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.ui_prostorefront_restore_purchases))
            }
        }
    }
}

/** One plan as a row: name, what it is, Play's price, and the buy button. */
@Composable
private fun PlanRow(
    offer: PlanOffer,
    enabled: Boolean,
    busy: Boolean,
    onBuy: () -> Unit,
) {
    val buyDescription = stringResource(
        R.string.ui_prostorefront_buy_description,
        offer.plan.title,
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(offer.plan.title, style = MaterialTheme.typography.bodyLarge)
            Text(
                offer.plan.blurb,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            offer.termsLabel?.let { terms ->
                Text(terms, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                text = offer.priceLabel ?: stringResource(R.string.ui_prostorefront_price_google),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(Modifier.width(12.dp))
        Button(
            onClick = onBuy,
            enabled = enabled,
            modifier = Modifier.heightIn(min = 48.dp).semantics {
                contentDescription = buyDescription
            },
        ) {
            if (busy) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Text(stringResource(R.string.ui_prostorefront_buy))
            }
        }
    }
}

/** An honest problem message with the one action that can help: try connecting again. */
@Composable
private fun StorefrontProblem(message: String, onRetry: (() -> Unit)?) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (onRetry != null) {
            TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.ui_prostorefront_try_again))
            }
        }
    }
}

private fun trialEndLabel(millis: Long): String =
    Dates.withYear(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate())
