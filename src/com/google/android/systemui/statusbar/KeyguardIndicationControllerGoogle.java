/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.google.android.systemui.statusbar;

import android.app.AlarmManager;
import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.graphics.drawable.Drawable;
import android.icu.text.DateFormat;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.text.format.Formatter;
import android.util.Log;
import android.view.accessibility.AccessibilityManager;

import androidx.annotation.Nullable;

import com.android.internal.app.IBatteryStats;
import com.android.internal.widget.LockPatternUtils;
import com.android.keyguard.KeyguardUpdateMonitor;
import com.android.keyguard.KeyguardUpdateMonitorCallback;
import com.android.keyguard.logging.KeyguardLogger;
import com.android.settingslib.fuelgauge.BatteryStatus;
import com.android.settingslib.fuelgauge.BatteryUtils;
import com.android.systemui.biometrics.AuthController;
import com.android.systemui.biometrics.FaceHelpMessageDeferralFactory;
import com.android.systemui.bouncer.domain.interactor.AlternateBouncerInteractor;
import com.android.systemui.bouncer.domain.interactor.BouncerInteractor;
import com.android.systemui.bouncer.domain.interactor.BouncerMessageInteractor;
import com.android.systemui.broadcast.BroadcastDispatcher;
import com.android.systemui.dagger.SysUISingleton;
import com.android.systemui.dagger.qualifiers.Background;
import com.android.systemui.dagger.qualifiers.Main;
import com.android.systemui.deviceentry.domain.interactor.BiometricMessageInteractor;
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryBiometricSettingsInteractor;
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryFaceAuthInteractor;
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryFingerprintAuthInteractor;
import com.android.systemui.dock.DockManager;
import com.android.systemui.keyguard.KeyguardIndication;
import com.android.systemui.keyguard.KeyguardIndicationRotateTextViewController;
import com.android.systemui.keyguard.ScreenLifecycle;
import com.android.systemui.keyguard.util.IndicationHelper;
import com.android.systemui.plugins.FalsingManager;
import com.android.systemui.plugins.statusbar.StatusBarStateController;
import com.android.systemui.securelockdevice.domain.interactor.SecureLockDeviceInteractor;
import com.android.systemui.settings.UserTracker;
import com.android.systemui.statusbar.KeyguardIndicationController;
import com.android.systemui.statusbar.phone.KeyguardBypassController;
import com.android.systemui.statusbar.policy.KeyguardStateController;
import com.android.systemui.tuner.TunerService;
import com.android.systemui.user.domain.interactor.UserLogoutInteractor;
import com.android.systemui.util.DeviceConfigProxy;
import com.android.systemui.util.concurrency.DelayableExecutor;
import com.android.systemui.util.settings.GlobalSettings;
import com.android.systemui.util.settings.SecureSettings;
import com.android.systemui.util.time.SystemClock;
import com.android.systemui.util.wakelock.WakeLock;

import com.google.android.systemui.googlebattery.AdaptiveChargingManager;
import com.google.android.systemui.power.PowerUtils;
import com.google.android.systemui.power.batterycharging.data.repository.BatteryChargingRepository;
import com.google.android.systemui.res.R;

import dagger.Lazy;

import java.text.NumberFormat;
import java.time.Instant;
import java.util.Date;
import java.util.concurrent.TimeUnit;

import javax.inject.Inject;

@SysUISingleton
public class KeyguardIndicationControllerGoogle extends KeyguardIndicationController {

    private static final String TAG = "KeyguardIndicationGoogle";
    private static final String ACTION_ADAPTIVE_CHARGING_DEADLINE_SET =
            "com.google.android.systemui.adaptivecharging.ADAPTIVE_CHARGING_DEADLINE_SET";
    private static final int CHARGE_LIMIT_LEVEL = 80;

    private final Context mContext;
    private final BroadcastDispatcher mBroadcastDispatcher;
    private final TunerService mTunerService;
    private final DeviceConfigProxy mDeviceConfig;
    private final SecureSettings mSecureSettings;
    private final GlobalSettings mGlobalSettings;
    private final UserTracker mUserTracker;
    private final SystemClock mSystemClock;
    private final ContentObserver mWirelessIncompatibleChargingObserver;
    private final ContentObserver mBatteryChargingObserver;
    protected AdaptiveChargingManager mAdaptiveChargingManager;

    private boolean mInited;
    private int mBatteryLevel;
    private boolean mAdaptiveChargingActive;
    private boolean mAdaptiveChargingEnabledInSettings;
    private long mEstimatedChargeCompletion;
    private KeyguardUpdateMonitorCallback mUpdateMonitorCallback;
    private Boolean mChargingStringV2Enabled = null;

    private final BroadcastReceiver mBroadcastReceiver =
            new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (ACTION_ADAPTIVE_CHARGING_DEADLINE_SET.equals(intent.getAction())) {
                        triggerAdaptiveChargingStatusUpdate();
                    }
                }
            };

    protected final AdaptiveChargingManager.AdaptiveChargingStatusReceiver
            mAdaptiveChargingStatusReceiver =
                    new AdaptiveChargingManager.AdaptiveChargingStatusReceiver() {
                        @Override
                        public void onReceiveStatus(String stage, int deadlineSecs) {
                            mExecutor.execute(() -> {
                                boolean wasActive = mAdaptiveChargingActive;
                                setAdaptiveChargingActive(
                                        AdaptiveChargingManager.isActive(stage, deadlineSecs));
                                long previousCompletion = mEstimatedChargeCompletion;
                                mEstimatedChargeCompletion =
                                        TimeUnit.SECONDS.toMillis(deadlineSecs + 29)
                                                + System.currentTimeMillis();
                                long delta =
                                        Math.abs(mEstimatedChargeCompletion - previousCompletion);
                                if (wasActive != mAdaptiveChargingActive
                                        || (mAdaptiveChargingActive && delta > 30000)) {
                                    updateDeviceEntryIndication(true);
                                }
                            });
                        }

                        @Override
                        public void onDestroyInterface() {}
                    };

    @Inject
    public KeyguardIndicationControllerGoogle(
            Context context,
            @Main Looper mainLooper,
            WakeLock.Builder wakeLockBuilder,
            KeyguardStateController keyguardStateController,
            StatusBarStateController statusBarStateController,
            KeyguardUpdateMonitor keyguardUpdateMonitor,
            DockManager dockManager,
            BroadcastDispatcher broadcastDispatcher,
            DevicePolicyManager devicePolicyManager,
            IBatteryStats iBatteryStats,
            UserManager userManager,
            @Main DelayableExecutor executor,
            @Background DelayableExecutor bgExecutor,
            FalsingManager falsingManager,
            AuthController authController,
            LockPatternUtils lockPatternUtils,
            ScreenLifecycle screenLifecycle,
            KeyguardBypassController keyguardBypassController,
            AccessibilityManager accessibilityManager,
            FaceHelpMessageDeferralFactory faceHelpMessageDeferral,
            KeyguardLogger keyguardLogger,
            AlternateBouncerInteractor alternateBouncerInteractor,
            BouncerInteractor bouncerInteractor,
            AlarmManager alarmManager,
            UserTracker userTracker,
            BouncerMessageInteractor bouncerMessageInteractor,
            IndicationHelper indicationHelper,
            DeviceEntryBiometricSettingsInteractor deviceEntryBiometricSettingsInteractor,
            BiometricMessageInteractor biometricMessageInteractor,
            DeviceEntryFingerprintAuthInteractor deviceEntryFingerprintAuthInteractor,
            DeviceEntryFaceAuthInteractor deviceEntryFaceAuthInteractor,
            UserLogoutInteractor userLogoutInteractor,
            Lazy<SecureLockDeviceInteractor> secureLockDeviceInteractor,
            TunerService tunerService,
            DeviceConfigProxy deviceConfigProxy,
            SystemClock systemClock,
            SecureSettings secureSettings,
            GlobalSettings globalSettings) {
        super(
                context,
                mainLooper,
                wakeLockBuilder,
                keyguardStateController,
                statusBarStateController,
                keyguardUpdateMonitor,
                dockManager,
                broadcastDispatcher,
                devicePolicyManager,
                iBatteryStats,
                userManager,
                executor,
                bgExecutor,
                falsingManager,
                authController,
                lockPatternUtils,
                screenLifecycle,
                keyguardBypassController,
                accessibilityManager,
                faceHelpMessageDeferral,
                keyguardLogger,
                alternateBouncerInteractor,
                bouncerInteractor,
                alarmManager,
                userTracker,
                bouncerMessageInteractor,
                indicationHelper,
                deviceEntryBiometricSettingsInteractor,
                biometricMessageInteractor,
                deviceEntryFingerprintAuthInteractor,
                deviceEntryFaceAuthInteractor,
                userLogoutInteractor,
                secureLockDeviceInteractor);
        mContext = context;
        mBroadcastDispatcher = broadcastDispatcher;
        mTunerService = tunerService;
        mDeviceConfig = deviceConfigProxy;
        mSecureSettings = secureSettings;
        mUserTracker = userTracker;
        mAdaptiveChargingManager = new AdaptiveChargingManager(context);
        mGlobalSettings = globalSettings;
        mSystemClock = systemClock;
        mWirelessIncompatibleChargingObserver =
                new ContentObserver(new Handler(mainLooper)) {
                    @Override
                    public void onChange(boolean selfChange) {
                        Log.d(TAG, "mWirelessIncompatibleChargingObserver.onChange");
                        updateDeviceEntryIndication(true);
                    }
                };
        mBatteryChargingObserver =
                new ContentObserver(new Handler(mainLooper)) {
                    @Override
                    public void onChange(boolean selfChange) {
                        Log.d(TAG, "mBatteryChargingObserver.onChange");
                        updateDeviceEntryIndication(true);
                    }
                };
    }

    @Override
    public void init() {
        super.init();
        if (mInited) {
            return;
        }
        mInited = true;
        mTunerService.addTunable(
                (key, newValue) -> refreshAdaptiveChargingEnabled(), "adaptive_charging_enabled");
        mDeviceConfig.addOnPropertiesChangedListener(
                "adaptive_charging",
                mExecutor,
                properties -> {
                    if (properties.getKeyset().contains("adaptive_charging_enabled")) {
                        triggerAdaptiveChargingStatusUpdate();
                    }
                });
        triggerAdaptiveChargingStatusUpdate();
        mBroadcastDispatcher.registerReceiver(
                mBroadcastReceiver,
                new IntentFilter(ACTION_ADAPTIVE_CHARGING_DEADLINE_SET),
                null,
                UserHandle.ALL);
        mGlobalSettings.registerContentObserverAsync(
                Settings.Global.getUriFor("wireless_incompatible_charging_state"),
                mWirelessIncompatibleChargingObserver);
        mGlobalSettings.registerContentObserverAsync(
                Settings.Global.getUriFor(BatteryChargingRepository.BODEGA_ENABLED),
                false,
                mBatteryChargingObserver);
    }

    @Override
    protected KeyguardUpdateMonitorCallback getKeyguardCallback() {
        if (mUpdateMonitorCallback == null) {
            mUpdateMonitorCallback = new GoogleKeyguardCallback();
        }
        return mUpdateMonitorCallback;
    }

    @Override
    protected void showTrustGrantedMessage(boolean dismissKeyguard, @Nullable String message) {
        if (message != null
                && (mGlobalSettings.getInt("chip_all_watch_unlocks", 0) != 0 || dismissKeyguard)) {
            // ActiveUnlockChipbarManager shows the message as a chip instead.
            message = "";
        }
        super.showTrustGrantedMessage(dismissKeyguard, message);
    }

    @Override
    protected boolean isPowerPluggedIn(BatteryStatus status, boolean isChargingOrFull) {
        if (status.isPluggedIn() && isChargingOrFull) {
            return true;
        }
        int userId = mUserTracker.getUserId();
        boolean isChargeLimitEnabled =
                PowerUtils.isChargeLimitEnabledForUser(mSecureSettings, userId);
        Log.d(TAG, "isChargeLimitEnabled= " + isChargeLimitEnabled + ", user= " + userId);
        if (status.level >= CHARGE_LIMIT_LEVEL && isChargeLimitEnabled) {
            Log.d(TAG, "Charge limit enabled, charging policy = " + status.chargingStatus);
            return status.chargingStatus == BatteryManager.CHARGING_POLICY_ADAPTIVE_LONGLIFE;
        }
        return false;
    }

    @Override
    protected boolean isBatteryDefender(BatteryStatus status) {
        return status.isBatteryDefender() && !isChargeLimitEnabled();
    }

    @Override
    protected String computePowerIndication() {
        if (!mPowerPluggedInWired
                && Settings.Global.getInt(
                                mContext.getContentResolver(),
                                "wireless_incompatible_charging_state",
                                0)
                        == 1) {
            Log.d(TAG, "computePowerIndication: wireless incompatible charging");
            return mContext.getString(
                    com.android.systemui.res.R.string.keyguard_plugged_in_incompatible_charger,
                    formatPercentage());
        }
        if (mPowerPluggedIn && mAdaptiveChargingEnabledInSettings && mAdaptiveChargingActive) {
            return mContext.getString(
                    R.string.adaptive_charging_time_estimate,
                    formatPercentage(),
                    mAdaptiveChargingManager.formatTimeToFull(mEstimatedChargeCompletion));
        }
        return super.computePowerIndication();
    }

    @Override
    protected String computePowerChargingStringIndication() {
        if (PowerUtils.isBatteryChargingEnabled(mGlobalSettings)) {
            String percentage = formatPercentage();
            if (PowerUtils.isBatteryChargingTtfSuppressed(
                            mGlobalSettings, mSystemClock.currentTimeMillis())
                    || mChargingTimeRemaining <= 0) {
                return mContext.getString(
                        R.string.keyguard_plugged_in_battery_charging, percentage);
            }
            return mContext.getString(
                    R.string.keyguard_indication_charging_time_battery_charging,
                    getChargingTimeFormatted(mContext, mChargingTimeRemaining),
                    percentage);
        }
        if (mChargingStatus == BatteryManager.CHARGING_POLICY_ADAPTIVE_LONGLIFE
                && isChargeLimitEnabled()) {
            String percentage = formatPercentage();
            if (mChargingTimeRemaining > 0 && mBatteryLevel < CHARGE_LIMIT_LEVEL) {
                if (isChargingStringV2Enabled()) {
                    return mContext.getString(
                            R.string.keyguard_indication_charging_time_charge_limit,
                            getChargingTimeFormatted(mContext, mChargingTimeRemaining),
                            percentage);
                }
                return mContext.getString(
                        R.string.keyguard_indication_charging_time_charge_limit_v1,
                        Formatter.formatShortElapsedTimeRoundingUpToMinutes(
                                mContext, mChargingTimeRemaining),
                        percentage);
            }
            if (mBatteryLevel >= CHARGE_LIMIT_LEVEL) {
                return mContext.getString(
                        R.string.keyguard_indication_charging_time_reach_charge_limit, percentage);
            }
        }
        if (mPowerCharged) {
            return mContext.getResources()
                    .getString(com.android.systemui.res.R.string.keyguard_charged);
        }
        // The base class adds the wattage, voltage and temperature, and knows the OEM chargers.
        if (!isChargingStringV2Enabled()
                || mChargingSpeed == BatteryStatus.CHARGING_OEM
                || isBatteryInfoEnabled()) {
            return super.computePowerChargingStringIndication();
        }
        // Stock picks the V2 ids through statusbar/util/KeyguardStringV2, whose methods R8
        // inlined here. Unlike V1, V2 has no battery-dead string.
        String percentage = formatPercentage();
        boolean hasChargingTime = mChargingTimeRemaining > 0;
        int chargingId;
        if (mPowerPluggedInWired) {
            switch (mChargingSpeed) {
                case BatteryStatus.CHARGING_FAST:
                    chargingId =
                            hasChargingTime
                                    ? R.string.keyguard_indication_charging_time_fast_v2
                                    : R.string.keyguard_plugged_in_charging_fast_v2;
                    break;
                case BatteryStatus.CHARGING_SLOWLY:
                    chargingId =
                            hasChargingTime
                                    ? R.string.keyguard_indication_charging_time_slowly_v2
                                    : R.string.keyguard_plugged_in_charging_slowly_v2;
                    break;
                default:
                    chargingId =
                            hasChargingTime
                                    ? R.string.keyguard_indication_charging_time_v2
                                    : R.string.keyguard_plugged_in_v2;
                    break;
            }
        } else if (mPowerPluggedInWireless) {
            chargingId =
                    hasChargingTime
                            ? R.string.keyguard_indication_charging_time_wireless_v2
                            : R.string.keyguard_plugged_in_wireless_v2;
        } else if (mPowerPluggedInDock) {
            chargingId =
                    hasChargingTime
                            ? R.string.keyguard_indication_charging_time_dock_v2
                            : R.string.keyguard_plugged_in_dock_v2;
        } else {
            chargingId =
                    hasChargingTime
                            ? R.string.keyguard_indication_charging_time_v2
                            : R.string.keyguard_plugged_in_v2;
        }
        if (hasChargingTime) {
            return mContext.getString(
                    chargingId,
                    getChargingTimeFormatted(mContext, mChargingTimeRemaining),
                    percentage);
        }
        return mContext.getString(chargingId, percentage);
    }

    private boolean isBatteryInfoEnabled() {
        return Settings.System.getIntForUser(
                        mContext.getContentResolver(),
                        Settings.System.LOCKSCREEN_BATTERY_INFO,
                        1,
                        UserHandle.USER_CURRENT)
                == 1;
    }

    private boolean isChargingStringV2Enabled() {
        if (mChargingStringV2Enabled == null) {
            mChargingStringV2Enabled = BatteryUtils.isChargingStringV2Enabled();
        }
        return mChargingStringV2Enabled;
    }

    private boolean isChargeLimitEnabled() {
        return PowerUtils.isChargeLimitEnabledForUser(mSecureSettings, mUserTracker.getUserId());
    }

    private String formatPercentage() {
        return NumberFormat.getPercentInstance().format(mBatteryLevel / 100f);
    }

    private String getChargingTimeFormatted(Context context, long chargingTimeRemaining) {
        if (!isChargingStringV2Enabled()) {
            return Formatter.formatShortElapsedTimeRoundingUpToMinutes(
                    context, chargingTimeRemaining);
        }
        long chargeCompletion = mSystemClock.currentTimeMillis() + chargingTimeRemaining;
        if (chargingTimeRemaining >= 900000) {
            // Round up to the next 15 minutes.
            chargeCompletion = 900000 * ((Math.abs(chargeCompletion) + 900000 - 1) / 900000);
        }
        return DateFormat.getInstanceForSkeleton(
                        android.text.format.DateFormat.getTimeFormatString(context))
                .format(Date.from(Instant.ofEpochMilli(chargeCompletion)));
    }

    private synchronized void refreshAdaptiveChargingEnabled() {
        mAdaptiveChargingEnabledInSettings =
                mAdaptiveChargingManager.isAvailable() && mAdaptiveChargingManager.isEnabled();
    }

    private void triggerAdaptiveChargingStatusUpdate() {
        mBackgroundExecutor.execute(() -> {
            refreshAdaptiveChargingEnabled();
            if (!mAdaptiveChargingEnabledInSettings) {
                mExecutor.execute(() -> setAdaptiveChargingActive(false));
                return;
            }
            mAdaptiveChargingManager.queryStatus(mAdaptiveChargingStatusReceiver);
        });
    }

    private void setAdaptiveChargingActive(boolean active) {
        if (mAdaptiveChargingActive == active) {
            return;
        }
        mAdaptiveChargingActive = active;
        mBackgroundExecutor.execute(
                () -> mGlobalSettings.putInt("adaptive_charging_active_state", active ? 1 : 0));
    }

    public void setReverseChargingMessage(CharSequence charSequence) {
        if (mStatusBarStateController.isDozing()) {
            return;
        }
        if (TextUtils.isEmpty(charSequence)) {
            mRotateTextViewController.hideIndication(
                    KeyguardIndicationRotateTextViewController.INDICATION_TYPE_REVERSE_CHARGING);
            return;
        }
        Drawable drawable = mContext.getDrawable(R.anim.reverse_charging_animation);
        mRotateTextViewController.updateIndication(
                KeyguardIndicationRotateTextViewController.INDICATION_TYPE_REVERSE_CHARGING,
                new KeyguardIndication.Builder()
                        .setMessage(charSequence)
                        .setIcon(drawable)
                        .setTextColor(getInitialTextColorState())
                        .build(),
                false);
    }

    protected class GoogleKeyguardCallback extends BaseKeyguardCallback {
        @Override
        public void onRefreshBatteryInfo(BatteryStatus status) {
            mBatteryLevel = status.level;
            super.onRefreshBatteryInfo(status);
            if (mPowerPluggedIn) {
                triggerAdaptiveChargingStatusUpdate();
            } else {
                setAdaptiveChargingActive(false);
            }
        }
    }
}
