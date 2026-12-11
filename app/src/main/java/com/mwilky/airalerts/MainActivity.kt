@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.mwilky.airalerts

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mwilky.airalerts.ui.AirAlertsTheme
import com.mwilky.airalerts.ui.HomeViewModel
import com.mwilky.airalerts.ui.MainAppNavigation
import com.mwilky.airalerts.ui.OnboardingScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as AirAlertsApp
        val onBuy = { app.licensing.purchase(this@MainActivity) }
        val onRestore = { app.licensing.restorePurchases() }
        setContent {
            AirAlertsTheme {
                val viewModel: HomeViewModel = viewModel()
                val onboarded by viewModel.onboarded.collectAsStateWithLifecycle()
                // Onboarding hands over to the tabs from the side, and back the way it came.
                val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
                val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
                AnimatedContent(
                    targetState = onboarded,
                    transitionSpec = {
                        if (initialState == null) {
                            // Opening the app: whatever comes after the loader just appears.
                            EnterTransition.None togetherWith ExitTransition.None
                        } else {
                            val opening = targetState == true
                            (slideInHorizontally(spatial) { if (opening) it else -it } + fadeIn(effects))
                                .togetherWith(slideOutHorizontally(spatial) { if (opening) -it else it } + fadeOut(effects))
                        }
                    },
                    label = "OnboardingAnimation"
                ) { state ->
                    when (state) {
                        null -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            LoadingIndicator()
                        }
                        false -> OnboardingScreen(onComplete = viewModel::completeOnboarding, onBuy = onBuy, onRestore = onRestore)
                        true -> MainAppNavigation(onBuy = onBuy, onRestore = onRestore)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val app = application as AirAlertsApp
        // Picks up a purchase made, restored or refunded, and permission/Bluetooth changes while away.
        app.licensing.refreshPurchases()
        app.environment.refresh()
    }
}
