package com.mwilky.airalerts

import android.app.Activity
import android.app.Application
import android.util.Log
import android.widget.Toast
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/**
 * A free trial, then a one-off purchase. The trial clock starts the first time the app opens and
 * lives in [AlertStore], so clearing the app's data or reinstalling starts it again. The purchase
 * is a single non-consumable Play product; Play remembers it across reinstalls and devices.
 *
 * Buzzes check [entitled] straight from the store, so a notification arriving in the background
 * never has to start a Play Billing connection.
 */
class Licensing(private val app: Application, private val store: AlertStore) {

    data class Status(
        val purchased: Boolean,
        val trialStartMillis: Long?,
        val now: Long,
        val priceText: String?,
        val pending: Boolean = false
    ) {
        val trialEndMillis: Long? get() = trialStartMillis?.plus(TRIAL_DURATION_MS)

        /** Whole days left, rounded up so the last partial day still reads as "1 day". */
        val trialDaysLeft: Int get() = trialEndMillis?.let { end ->
            ((end - now + DAY_MS - 1) / DAY_MS).toInt().coerceIn(0, TRIAL_DAYS)
        } ?: TRIAL_DAYS

        val trialExpired: Boolean get() = trialEndMillis?.let { now >= it } ?: false

        /** No trial start yet means the app has never been opened, so the trial hasn't begun. */
        val entitled: Boolean get() = purchased || !trialExpired
    }

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val priceText = MutableStateFlow<String?>(null)
    private val pending = MutableStateFlow(false)
    @Volatile
    private var productDetails: ProductDetails? = null

    val status: StateFlow<Status> = statusFlow(store.purchased, store.trialStartMillis, priceText, pending).stateIn(
        scope,
        SharingStarted.WhileSubscribed(5_000),
        Status(purchased = false, trialStartMillis = null, now = System.currentTimeMillis(), priceText = null)
    )

    private val billing: BillingClient = BillingClient.newBuilder(app)
        .setListener { result, purchases -> onPurchasesUpdated(result, purchases) }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    init {
        scope.launch { store.startTrialIfNeeded() }
        billing.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                    Log.w(TAG, "billing setup failed: ${result.debugMessage}")
                    return
                }
                refreshPurchases()
                queryProductDetails(onReady = null)
            }

            override fun onBillingServiceDisconnected() {
                // enableAutoServiceReconnection() retries.
            }
        })
    }

    /**
     * Re-reads Play's purchase cache. Cheap; called on resume so refunds and restores land. Also
     * fetches the product again if it hadn't arrived, so the price shows without a restart.
     */
    fun refreshPurchases() {
        if (!billing.isReady) return
        if (productDetails == null) queryProductDetails(onReady = null)
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.INAPP)
            .build()
        billing.queryPurchasesAsync(params) { result, purchases ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) applyPurchases(purchases)
        }
    }

    /** Explicit restore triggered by the user, always showing feedback on the outcome. */
    fun restorePurchases() {
        if (!billing.isReady) {
            showToast(R.string.license_unavailable)
            return
        }
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.INAPP)
            .build()
        billing.queryPurchasesAsync(params) { result, purchases ->
            if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                Log.w(TAG, "restorePurchases failed: ${result.debugMessage}")
                showToast(R.string.license_unavailable)
                return@queryPurchasesAsync
            }
            when (applyPurchases(purchases)) {
                PurchaseOutcome.OWNED -> showToast(R.string.license_restored)
                PurchaseOutcome.PENDING -> showToast(R.string.license_pending_toast)
                PurchaseOutcome.NONE -> showToast(R.string.license_restore_none)
            }
        }
    }

    /**
     * Opens Play's purchase sheet, fetching the product first if it hasn't loaded yet. Says so if
     * Play can't be reached or hasn't sent the product, rather than doing nothing.
     */
    fun purchase(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        val details = productDetails
        if (details != null) {
            launchBillingFlow(activity, details)
        } else {
            val activityRef = WeakReference(activity)
            // Play doesn't always answer when it can't reconnect, so give up after a few seconds.
            var answered = false
            val timeout = scope.launch {
                delay(PURCHASE_TIMEOUT_MS)
                if (!answered) {
                    answered = true
                    showUnavailable()
                }
            }
            queryProductDetails(
                onReady = {
                    if (!answered) {
                        answered = true
                        timeout.cancel()
                        activityRef.get()?.takeIf { a -> !a.isFinishing && !a.isDestroyed }
                            ?.let { a -> launchBillingFlow(a, it) }
                    }
                },
                onUnavailable = { scope.launch { if (!answered) { answered = true; timeout.cancel(); showUnavailable() } } }
            )
        }
    }

    private fun showUnavailable() = showToast(R.string.license_unavailable)

    private fun showToast(messageRes: Int) {
        scope.launch { Toast.makeText(app, messageRes, Toast.LENGTH_SHORT).show() }
    }

    private fun launchBillingFlow(activity: Activity, details: ProductDetails) {
        if (activity.isFinishing || activity.isDestroyed) return
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(details).build())
            )
            .build()
        val result = billing.launchBillingFlow(activity, params)
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            Log.w(TAG, "launchBillingFlow failed: ${result.debugMessage}")
            showUnavailable()
        }
    }

    private fun queryProductDetails(onReady: ((ProductDetails) -> Unit)?, onUnavailable: (() -> Unit)? = null) {
        if (!billing.isReady) {
            onUnavailable?.invoke()
            return
        }
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(PRODUCT_ID)
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build()
                )
            )
            .build()
        billing.queryProductDetailsAsync(params) { result, queryResult ->
            if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                Log.w(TAG, "queryProductDetails failed: ${result.debugMessage}")
                onUnavailable?.invoke()
                return@queryProductDetailsAsync
            }
            // Missing until the product exists and is active in Play Console.
            val details = queryResult.productDetailsList.firstOrNull { it.productId == PRODUCT_ID }
            if (details == null) {
                Log.w(TAG, "no $PRODUCT_ID product on Google Play")
                onUnavailable?.invoke()
                return@queryProductDetailsAsync
            }
            productDetails = details
            priceText.value = details.oneTimePurchaseOfferDetails?.formattedPrice
            onReady?.let { scope.launch { it(details) } }
        }
    }

    private fun onPurchasesUpdated(result: BillingResult, purchases: List<Purchase>?) {
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                val outcome = purchases?.let { applyPurchases(it, fromFlow = true) }
                if (outcome == PurchaseOutcome.PENDING) showToast(R.string.license_pending_toast)
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> refreshPurchases()
            BillingClient.BillingResponseCode.USER_CANCELED -> Unit
            else -> {
                Log.w(TAG, "purchase update failed: ${result.debugMessage}")
                showUnavailable()
            }
        }
    }

    private enum class PurchaseOutcome { OWNED, PENDING, NONE }

    /**
     * Purchases [fromFlow] come from the purchase sheet and only ever add; a full
     * [refreshPurchases] result is the whole truth and can also take the unlock away (a refund).
     */
    private fun applyPurchases(purchases: List<Purchase>, fromFlow: Boolean = false): PurchaseOutcome {
        var owned = false
        var hasPending = false
        for (purchase in purchases) {
            if (PRODUCT_ID !in purchase.products) continue
            when (purchase.purchaseState) {
                Purchase.PurchaseState.PURCHASED -> {
                    owned = true
                    // Play refunds a purchase that isn't acknowledged within three days.
                    if (!purchase.isAcknowledged) acknowledge(purchase)
                }
                Purchase.PurchaseState.PENDING -> hasPending = true
            }
        }
        pending.value = !owned && hasPending
        if (owned || !fromFlow) scope.launch { store.setPurchased(owned) }
        return when {
            owned -> PurchaseOutcome.OWNED
            hasPending -> PurchaseOutcome.PENDING
            else -> PurchaseOutcome.NONE
        }
    }

    private fun acknowledge(purchase: Purchase) {
        val params = AcknowledgePurchaseParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build()
        billing.acknowledgePurchase(params) { result ->
            if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                Log.w(TAG, "acknowledgePurchase failed: ${result.debugMessage}")
            }
        }
    }

    companion object {
        private const val TAG = "AirAlerts"

        /** The one-off product to create in Play Console (Monetise > Products > In-app products). */
        const val PRODUCT_ID = "unlock"
        const val TRIAL_DAYS = 30
        private const val DAY_MS = 24 * 60 * 60 * 1000L
        private const val TRIAL_DURATION_MS = TRIAL_DAYS * DAY_MS
        private const val CLOCK_TICK_MS = 60_000L
        private const val PURCHASE_TIMEOUT_MS = 5_000L

        /** Whether buzzes are allowed now, read from the store without touching Play Billing. */
        suspend fun entitled(store: AlertStore, now: Long = System.currentTimeMillis()): Boolean =
            Status(store.purchased.first(), store.trialStartMillis.first(), now, priceText = null).entitled

        /**
         * Emits [Status] as inputs change and ticks at most once a minute while a trial is active.
         * Stops ticking once unlocked, expired, or before the trial starts.
         */
        @OptIn(ExperimentalCoroutinesApi::class)
        internal fun statusFlow(
            purchased: Flow<Boolean>,
            trialStartMillis: Flow<Long?>,
            priceText: Flow<String?>,
            pending: Flow<Boolean> = flowOf(false),
            now: () -> Long = System::currentTimeMillis,
            tickMillis: Long = CLOCK_TICK_MS
        ): Flow<Status> = combine(purchased, trialStartMillis, priceText, pending) { isPurchased, start, price, isPending ->
            StatusInputs(isPurchased, start, price, isPending)
        }.transformLatest { (isPurchased, start, price, isPending) ->
            while (true) {
                val current = Status(isPurchased, start, now(), price, pending = isPending)
                emit(current)
                val end = current.trialEndMillis
                if (isPurchased || current.trialExpired || end == null) break
                delay(minOf(tickMillis, (end - current.now).coerceAtLeast(1L)))
            }
        }

        private data class StatusInputs(
            val purchased: Boolean,
            val trialStartMillis: Long?,
            val priceText: String?,
            val pending: Boolean
        )
    }
}
