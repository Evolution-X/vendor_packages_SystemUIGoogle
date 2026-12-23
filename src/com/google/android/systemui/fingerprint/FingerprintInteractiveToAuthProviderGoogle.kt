/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.google.android.systemui.fingerprint

import android.content.Context
import android.database.ContentObserver
import android.hardware.biometrics.common.AuthenticateReason
import android.provider.Settings
import com.android.systemui.biometrics.FingerprintInteractiveToAuthProvider
import com.android.systemui.common.coroutine.ChannelExt.trySendWithFailureLogging
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.user.domain.interactor.SelectedUserInteractor
import com.android.systemui.util.settings.SecureSettings
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import com.google.hardware.biometrics.parcelables.fingerprint.PressToAuthParcelable
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn

class FingerprintInteractiveToAuthProviderGoogle
@Inject
constructor(
    @Background backgroundDispatcher: CoroutineDispatcher,
    private val context: Context,
    private val secureSettings: SecureSettings,
    selectedUserInteractor: SelectedUserInteractor,
) : FingerprintInteractiveToAuthProvider {

    override val enabledForCurrentUser: Flow<Boolean> =
        selectedUserInteractor.selectedUser
            .flatMapLatest { currentUserId ->
                val getCurrentSettingValue = { isEnabled(currentUserId) }
                conflatedCallbackFlow {
                    val callback =
                        object : ContentObserver(null) {
                            override fun onChange(selfChange: Boolean) {
                                trySendWithFailureLogging(
                                    getCurrentSettingValue(),
                                    TAG,
                                    "setting value updated",
                                )
                            }
                        }
                    secureSettings.registerContentObserverSync(
                        Settings.Secure.getUriFor(SFPS_PERFORMANT_AUTH_ENABLED),
                        true,
                        callback,
                    )
                    trySendWithFailureLogging(
                        getCurrentSettingValue(),
                        TAG,
                        "emitting initial value",
                    )
                    awaitClose { secureSettings.unregisterContentObserverSync(callback) }
                }
            }
            .flowOn(backgroundDispatcher)

    override fun getVendorExtension(userId: Int): AuthenticateReason.Vendor =
        AuthenticateReason.Vendor().apply {
            extension.setParcelable(
                PressToAuthParcelable().apply { pressToAuthEnabled = isEnabled(userId) }
            )
        }

    override fun isEnabled(userId: Int): Boolean {
        val defaultValue =
            if (
                context.resources.getBoolean(
                    com.android.internal.R.bool.config_performantAuthDefault
                )
            ) {
                1
            } else {
                0
            }
        return secureSettings.getIntForUser(SFPS_PERFORMANT_AUTH_ENABLED, defaultValue, userId) == 0
    }

    private companion object {
        const val TAG = "FingerprintInteractiveToAuthProviderGoogle"
        const val SFPS_PERFORMANT_AUTH_ENABLED = "sfps_performant_auth_enabled_v2"
    }
}
