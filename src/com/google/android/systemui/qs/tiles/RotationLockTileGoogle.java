/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.google.android.systemui.qs.tiles;

import static com.android.systemui.statusbar.policy.dagger.StatusBarPolicyModule.DEVICE_STATE_ROTATION_LOCK_DEFAULTS;

import android.hardware.SensorPrivacyManager;
import android.os.Handler;
import android.os.Looper;

import com.android.internal.logging.MetricsLogger;
import com.android.systemui.dagger.qualifiers.Background;
import com.android.systemui.dagger.qualifiers.Main;
import com.android.systemui.plugins.ActivityStarter;
import com.android.systemui.plugins.FalsingManager;
import com.android.systemui.plugins.qs.QSTile.BooleanState;
import com.android.systemui.plugins.statusbar.StatusBarStateController;
import com.android.systemui.qs.QSHost;
import com.android.systemui.qs.QsEventLogger;
import com.android.systemui.qs.logging.QSLogger;
import com.android.systemui.qs.tiles.RotationLockTile;
import com.android.systemui.res.R;
import com.android.systemui.statusbar.policy.BatteryController;
import com.android.systemui.statusbar.policy.DevicePostureController;
import com.android.systemui.statusbar.policy.KeyguardStateController;
import com.android.systemui.statusbar.policy.RotationLockController;
import com.android.systemui.util.settings.SecureSettings;

import javax.inject.Inject;
import javax.inject.Named;

/** Rotation tile that also shows the fold posture on devices with per-posture rotation lock. */
public class RotationLockTileGoogle extends RotationLockTile {
    private final boolean mIsPerDeviceStateRotationLockEnabled;
    private final DevicePostureController mDevicePostureController;

    @Inject
    public RotationLockTileGoogle(
            QSHost host,
            QsEventLogger uiEventLogger,
            @Background Looper backgroundLooper,
            @Main Handler mainHandler,
            FalsingManager falsingManager,
            MetricsLogger metricsLogger,
            StatusBarStateController statusBarStateController,
            ActivityStarter activityStarter,
            QSLogger qsLogger,
            RotationLockController rotationLockController,
            SensorPrivacyManager privacyManager,
            BatteryController batteryController,
            SecureSettings secureSettings,
            @Named(DEVICE_STATE_ROTATION_LOCK_DEFAULTS) String[] deviceStateRotationLockDefaults,
            DevicePostureController devicePostureController,
            KeyguardStateController keyguardStateController) {
        super(
                host,
                uiEventLogger,
                backgroundLooper,
                mainHandler,
                falsingManager,
                metricsLogger,
                statusBarStateController,
                activityStarter,
                qsLogger,
                rotationLockController,
                privacyManager,
                batteryController,
                secureSettings,
                keyguardStateController);
        mDevicePostureController = devicePostureController;
        mIsPerDeviceStateRotationLockEnabled = deviceStateRotationLockDefaults.length > 0;
    }

    @Override
    protected void handleUpdateState(BooleanState state, Object arg) {
        super.handleUpdateState(state, arg);
        if (mIsPerDeviceStateRotationLockEnabled) {
            state.secondaryLabel = getSecondaryLabelWithPosture(state);
            state.stateDescription = state.secondaryLabel;
        }
    }

    private CharSequence getSecondaryLabelWithPosture(BooleanState state) {
        CharSequence stateText =
                mContext.getResources().getStringArray(R.array.tile_states_rotation)[state.state];
        int postureResId =
                mDevicePostureController.getDevicePosture()
                                == DevicePostureController.DEVICE_POSTURE_CLOSED
                        ? R.string.quick_settings_rotation_posture_folded
                        : R.string.quick_settings_rotation_posture_unfolded;
        return new StringBuilder()
                .append(stateText)
                .append(" / ")
                .append(mContext.getString(postureResId))
                .toString();
    }
}
