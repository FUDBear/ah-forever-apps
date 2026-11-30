package com.tms.ahforever.app

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClient.ProductType
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.acknowledgePurchase
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

/**
 * The yearly no-ads membership. It renews each year until cancelled, and hides every ad while it's active.
 * Nothing else changes for members: the prices and tools are the same for everyone.
 *
 * The purchase belongs to the person's Google account, so there's no login. The subscription has to be created
 * in the Play Console (product id below, one yearly base plan) before the store can find it. Until then a debug
 * build started with `--ez fakeStore true` uses a stand-in store that charges nothing, like Xcode's local store
 * for the iPhone app.
 */
class Membership(context: Context, private val scope: CoroutineScope, private val useStandInStore: Boolean = false) : PurchasesUpdatedListener {
    companion object {
        const val PRODUCT_ID = "com.tms.ahforever.noads.yearly"
        /** Remembers the last known state, so ads don't flash on screen at launch for a member. */
        private const val CACHE_KEY = "ahf.member"
        private const val STAND_IN_KEY = "ahf.standInMember"
        const val MANAGE_URL = "https://play.google.com/store/account/subscriptions?sku=$PRODUCT_ID&package=com.tms.ahforever"
    }

    private val preferences: SharedPreferences = context.getSharedPreferences("membership", Context.MODE_PRIVATE)
    private val client: BillingClient = BillingClient.newBuilder(context.applicationContext)
        .setListener(this)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()
    private var product: ProductDetails? = null

    /** The yearly price as the store shows it; null until it loads, or when the product can't be found. */
    var price: String? by mutableStateOf(null)
        private set
    var isMember: Boolean by mutableStateOf(preferences.getBoolean(CACHE_KEY, false))
        private set
    var willRenew: Boolean by mutableStateOf(true)
        private set
    /** Set once the store has been asked for the product, found or not. */
    var hasLoaded: Boolean by mutableStateOf(false)
        private set
    /** Why the last purchase or restore didn't go through, to show under the buttons. */
    var problem: String? by mutableStateOf(null)
        private set

    /** Loads the product and checks for an active membership. */
    suspend fun start() {
        if (useStandInStore) {
            price = "$19.99"
            hasLoaded = true
            remember(preferences.getBoolean(STAND_IN_KEY, false))
            return
        }
        if (connect()) {
            val wanted = QueryProductDetailsParams.Product.newBuilder().setProductId(PRODUCT_ID).setProductType(ProductType.SUBS).build()
            val found = client.queryProductDetails(QueryProductDetailsParams.newBuilder().setProductList(listOf(wanted)).build())
            product = found.productDetailsList?.firstOrNull()
            price = product?.subscriptionOfferDetails?.firstOrNull()?.pricingPhases?.pricingPhaseList?.lastOrNull()?.formattedPrice
        }
        hasLoaded = true
        refreshEntitlement()
    }

    private suspend fun connect(): Boolean {
        if (client.isReady) return true
        return suspendCoroutine { continuation ->
            var answered = false
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (!answered) { answered = true; continuation.resume(result.responseCode == BillingResponseCode.OK) }
                }
                override fun onBillingServiceDisconnected() {
                    if (!answered) { answered = true; continuation.resume(false) }
                }
            })
        }
    }

    suspend fun refreshEntitlement() {
        if (useStandInStore) return
        // Without the store there's nothing new to learn, so the last known answer stands.
        if (!connect()) return
        val owned = client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(ProductType.SUBS).build())
        if (owned.billingResult.responseCode != BillingResponseCode.OK) return
        val active = owned.purchasesList.firstOrNull { PRODUCT_ID in it.products && it.purchaseState == Purchase.PurchaseState.PURCHASED }
        if (active != null) {
            willRenew = active.isAutoRenewing
            // Google refunds a purchase that isn't acknowledged within three days.
            if (!active.isAcknowledged) {
                client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(active.purchaseToken).build())
            }
        }
        remember(active != null)
    }

    private fun remember(member: Boolean) {
        isMember = member
        preferences.edit().putBoolean(CACHE_KEY, member).apply()
    }

    /** Opens Google Play's purchase sheet. */
    fun buy(activity: Activity) {
        problem = null
        if (useStandInStore) {
            preferences.edit().putBoolean(STAND_IN_KEY, true).apply()
            remember(true)
            return
        }
        val product = product ?: return
        val offer = product.subscriptionOfferDetails?.firstOrNull()?.offerToken ?: return
        val item = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(product).setOfferToken(offer).build()
        val result = client.launchBillingFlow(activity, BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(item)).build())
        if (result.responseCode != BillingResponseCode.OK) problem = "The purchase didn't go through. (${result.debugMessage})"
    }

    /** What the purchase sheet returned, and renewals or purchases made while the app is open. */
    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        when (result.responseCode) {
            BillingResponseCode.OK -> {
                if (purchases.orEmpty().any { it.purchaseState == Purchase.PurchaseState.PENDING }) {
                    problem = "The purchase is waiting for approval. Ads will go away once it's approved."
                }
                scope.launch { refreshEntitlement() }
            }
            BillingResponseCode.USER_CANCELED -> Unit
            BillingResponseCode.ITEM_ALREADY_OWNED -> scope.launch { refreshEntitlement() }
            else -> problem = "The purchase didn't go through. (${result.debugMessage})"
        }
    }

    /** Picks up a membership bought on another device or before reinstalling. */
    suspend fun restore() {
        problem = null
        if (!useStandInStore && !connect()) {
            problem = "Couldn't reach Google Play to restore. Check your connection and try again."
            return
        }
        refreshEntitlement()
        if (!isMember) problem = "No active membership was found on this Google account."
    }

    /** Only in the stand-in store: ends the pretend membership, so the offer can be seen again. */
    fun endStandInMembership() {
        if (!useStandInStore) return
        preferences.edit().putBoolean(STAND_IN_KEY, false).apply()
        remember(false)
    }

    val isStandIn: Boolean get() = useStandInStore
}

val LocalMembership = staticCompositionLocalOf<Membership?> { null }
