/*
 * SPDX-FileCopyrightText: 2019 The Android Open Source Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.google.android.systemui.dagger;

import static com.android.systemui.Dependency.ALLOW_NOTIFICATION_LONG_PRESS_NAME;
import static com.android.systemui.Dependency.LEAK_REPORT_EMAIL_NAME;

import android.app.Service;
import android.content.Context;
import android.hardware.SensorPrivacyManager;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.IThermalService;
import android.os.ServiceManager;

import com.android.keyguard.KeyguardViewController;
import com.android.systemui.CoreStartable;
import com.android.systemui.ScreenDecorationsModule;
import com.android.systemui.accessibility.AccessibilityModule;
import com.android.systemui.accessibility.SystemActionsModule;
import com.android.systemui.accessibility.data.repository.AccessibilityRepositoryModule;
import com.android.systemui.actioncorner.ActionCornerModule;
import com.android.systemui.ambientcue.AmbientCueModule;
import com.android.systemui.apps.data.AppsDataModule;
import com.android.systemui.biometrics.FingerprintInteractiveToAuthProvider;
import com.android.systemui.biometrics.FingerprintInteractiveToAuthProviderImpl;
import com.android.systemui.biometrics.FingerprintReEnrollNotification;
import com.android.systemui.brightness.dialog.dagger.BrightnessDialogModule;
import com.android.systemui.communal.dagger.CommunalStartableModule;
import com.android.systemui.controls.controller.ControlsTileResourceConfiguration;
import com.android.systemui.controls.dagger.ControlsModule;
import com.android.systemui.controls.shared.PackageSignatureChecker;
import com.android.systemui.coroutine.CoroutineDumperModule;
import com.android.systemui.cursorposition.CursorPositionModule;
import com.android.systemui.dagger.SysUISingleton;
import com.android.systemui.dagger.qualifiers.Background;
import com.android.systemui.desktop.DesktopHeadsUpAppearanceControllerStartable;
import com.android.systemui.display.data.repository.DisplayPhoneModule;
import com.android.systemui.display.ui.viewmodel.ConnectingDisplayViewModel;
import com.android.systemui.display.wireless.dagger.WirelessConnectedDisplaysModule;
import com.android.systemui.doze.DozeHost;
import com.android.systemui.education.dagger.ContextualEducationModule;
import com.android.systemui.emergency.EmergencyGestureModule;
import com.android.systemui.flags.FeatureFlags;
import com.android.systemui.inputdevice.tutorial.KeyboardTouchpadTutorialModule;
import com.android.systemui.inputmethod.ImeSwitcherMenuModule;
import com.android.systemui.keyboard.shortcut.ShortcutHelperModule;
import com.android.systemui.keyguard.dagger.KeyguardModule;
import com.android.systemui.keyguard.dagger.StandardLockscreenStartableModule;
import com.android.systemui.keyguard.shared.model.KeyguardSection;
import com.android.systemui.keyguard.ui.view.layout.blueprints.KeyguardBlueprintModule;
import com.android.systemui.keyguard.ui.view.layout.sections.KeyguardSectionsModule;
import com.android.systemui.lowlight.dagger.ScreenAwareLightModeMonitorModule;
import com.android.systemui.media.dagger.MediaModule;
import com.android.systemui.media.muteawait.MediaMuteAwaitConnectionCli;
import com.android.systemui.media.nearby.NearbyMediaDevicesManager;
import com.android.systemui.navigationbar.NavigationBarControllerModule;
import com.android.systemui.plugins.BcSmartspaceConfigPlugin;
import com.android.systemui.plugins.BcSmartspaceDataPlugin;
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementProvider;
import com.android.systemui.plugins.qs.QSFactory;
import com.android.systemui.qs.QSFragmentStartableModule;
import com.android.systemui.qs.QsEventLogger;
import com.android.systemui.qs.dagger.QSModuleBase;
import com.android.systemui.qs.panels.dagger.PanelsModuleBase;
import com.android.systemui.qs.panels.data.repository.DefaultLargeTilesRepository;
import com.android.systemui.qs.pipeline.dagger.QSPipelineStartableModule;
import com.android.systemui.qs.pipeline.domain.model.AutoAddable;
import com.android.systemui.qs.pipeline.shared.TileSpec;
import com.android.systemui.qs.shared.model.TileCategory;
import com.android.systemui.qs.tileimpl.QSFactoryImpl;
import com.android.systemui.qs.tileimpl.QSTileImpl;
import com.android.systemui.qs.tiles.RotationLockTile;
import com.android.systemui.qs.tiles.base.shared.model.QSTileConfig;
import com.android.systemui.qs.tiles.base.shared.model.QSTileUIConfig;
import com.android.systemui.reardisplay.RearDisplayModule;
import com.android.systemui.recents.Recents;
import com.android.systemui.recents.RecentsImplementation;
import com.android.systemui.recents.RecentsModule;
import com.android.systemui.rotationlock.RotationLockNewModule;
import com.android.systemui.scene.SceneContainerFrameworkModule;
import com.android.systemui.settings.MultiUserUtilsModule;
import com.android.systemui.settings.UserTracker;
import com.android.systemui.shade.NotificationShadeWindowControllerImpl;
import com.android.systemui.shade.ShadeModule;
import com.android.systemui.shared.clocks.ClockAssetManager;
import com.android.systemui.smartspace.config.BcSmartspaceConfigProvider;
import com.android.systemui.smartspace.dagger.SmartspaceModule;
import com.android.systemui.startable.Dependencies;
import com.android.systemui.statusbar.CommandQueue;
import com.android.systemui.statusbar.KeyguardIndicationController;
import com.android.systemui.statusbar.NotificationLockscreenUserManager;
import com.android.systemui.statusbar.NotificationLockscreenUserManagerImpl;
import com.android.systemui.statusbar.NotificationShadeWindowController;
import com.android.systemui.statusbar.SysuiStatusBarStateController;
import com.android.systemui.statusbar.notification.headsup.HeadsUpModule;
import com.android.systemui.statusbar.phone.CentralSurfaces;
import com.android.systemui.statusbar.phone.DozeServiceHost;
import com.android.systemui.statusbar.phone.StatusBarKeyguardViewManager;
import com.android.systemui.statusbar.phone.dagger.StatusBarPhoneModule;
import com.android.systemui.statusbar.quickactions.av.data.repository.VideoChatRepository;
import com.android.systemui.statusbar.policy.DeviceProvisionedController;
import com.android.systemui.statusbar.policy.DeviceProvisionedControllerImpl;
import com.android.systemui.statusbar.policy.IndividualSensorPrivacyController;
import com.android.systemui.statusbar.policy.IndividualSensorPrivacyControllerImpl;
import com.android.systemui.statusbar.policy.SensorPrivacyController;
import com.android.systemui.statusbar.policy.SensorPrivacyControllerImpl;
import com.android.systemui.theme.ThemeOverlayController;
import com.android.systemui.toast.ToastModule;
import com.android.systemui.topwindoweffects.dagger.TopLevelWindowEffectsModule;
import com.android.systemui.touchpad.tutorial.TouchpadTutorialModule;
import com.android.systemui.unfold.SysUIUnfoldStartableModule;
import com.android.systemui.unfold.UnfoldTransitionModule;
import com.android.systemui.user.domain.interactor.SelectedUserInteractor;
import com.android.systemui.util.kotlin.SysUICoroutinesModule;
import com.android.systemui.util.settings.SecureSettings;
import com.android.systemui.wallpapers.dagger.WallpaperModule;

import com.google.android.systemui.DisplayCutoutEmulationAdapter;
import com.google.android.systemui.GoogleServices;
import com.google.android.systemui.ambientmusic.nonpixel.NonPixelAmbientIndicationCoreStartable;
import com.google.android.systemui.assist.AssistGoogleModule;
import com.google.android.systemui.batterysaver.BatterySaverGoogleModule;
import com.google.android.systemui.biometrics.BiometricsGoogleModule;
import com.google.android.systemui.clipboardoverlay.ClipboardOverlayGoogleModule;
import com.google.android.systemui.clocks.GoogleClockAssetManager;
import com.google.android.systemui.columbus.legacy.ColumbusModule;
import com.google.android.systemui.communal.posturing.dagger.PosturingModule;
import com.google.android.systemui.compose.ComposeHsvStartable;
import com.google.android.systemui.contextualcursor.dagger.ContextualCursorGoogleModule;
import com.google.android.systemui.controls.GoogleControlsTileResourceConfigurationImpl;
import com.google.android.systemui.controls.shared.PackageSignatureCheckerGoogle;
import com.google.android.systemui.coversheet.CoversheetService;
import com.google.android.systemui.crossdeviceunlock.CrossDeviceUnlockModule;
import com.google.android.systemui.desktopeffects.data.repository.DesktopEffectsRepository;
import com.google.android.systemui.desktopeffects.data.repository.VideoChatRepositoryImpl;
import com.google.android.systemui.dreamliner.WirelessCharger;
import com.google.android.systemui.dreamliner.WirelessChargerImpl;
import com.google.android.systemui.dreamliner.kitt.KittSessionStateRepository;
import com.google.android.systemui.dreamliner.kitt.KittSessionStateRepositoryImpl;
import com.google.android.systemui.dreams.complication.dagger.DreamWeatherComplicationModule;
import com.google.android.systemui.dreams.suppression.AndroidAutoAodSuppressionStartable;
import com.google.android.systemui.dreams.suppression.dagger.ActivityRecognitionCHREModule;
import com.google.android.systemui.fingerprint.FingerprintInteractiveToAuthProviderGoogle;
import com.google.android.systemui.fingerprint.FingerprintReEnrollNotificationGoogle;
import com.google.android.systemui.gesture.GestureModule;
import com.google.android.systemui.keyguard.AmbientIndicationCoreStartable;
import com.google.android.systemui.keyguard.dagger.KeyguardGoogleModule;
import com.google.android.systemui.keyguard.data.quickaffordance.KeyguardDataQuickAffordanceGoogleModule;
import com.google.android.systemui.keyguard.ui.composable.elements.BatteryChargingElementProvider;
import com.google.android.systemui.keyguard.ui.composable.elements.GoogleAmbientIndicationElementProvider;
import com.google.android.systemui.keyguard.ui.sections.BatteryChargingPopupMenuSection;
import com.google.android.systemui.keyguard.ui.sections.DefaultAmbientIndicationAreaSection;
import com.google.android.systemui.lowlightclock.dagger.LowLightClockDreamModule;
import com.google.android.systemui.power.PowerModuleGoogle;
import com.google.android.systemui.qs.launcher.LauncherTileService;
import com.google.android.systemui.qs.panels.data.repository.DefaultLargeTilesRepositoryGoogleImpl;
import com.google.android.systemui.qs.pipeline.domain.autoaddable.ReverseChargingAutoAddable;
import com.google.android.systemui.qs.tiles.OverlayToggleTile;
import com.google.android.systemui.qs.tiles.ReverseChargingTile;
import com.google.android.systemui.qs.tiles.RotationLockTileGoogle;
import com.google.android.systemui.qs.tiles.impl.batterycharging.BatteryChargingTileModule;
import com.google.android.systemui.res.R;
import com.google.android.systemui.reversecharging.ReverseWirelessCharger;
import com.google.android.systemui.screencapture.common.GoogleScreenCaptureModule;
import com.google.android.systemui.screencapture.common.ScreenCaptureModuleGoogle;
import com.google.android.systemui.screenshot.GoogleScreenshotModule;
import com.google.android.systemui.selectiontoolbar.dagger.SelectionToolbarGoogleModule;
import com.google.android.systemui.setup.SetupWizardStartable;
import com.google.android.systemui.smartspace.BcSmartspaceDataProvider;
import com.google.android.systemui.smartspace.DateSmartspaceDataProvider;
import com.google.android.systemui.smartspace.KeyguardSmartspaceStartable;
import com.google.android.systemui.smartspace.WeatherSmartspaceDataProvider;
import com.google.android.systemui.smartspace.dagger.SmartspaceGoogleModule;
import com.google.android.systemui.statusbar.KeyguardIndicationControllerGoogle;
import com.google.android.systemui.statusbar.chips.dagger.StatusBarChipsGoogleModule;
import com.google.android.systemui.statusbar.dagger.CentralSurfacesModuleGoogle;
import com.google.android.systemui.statusbar.dagger.StartCentralSurfacesModuleGoogle;
import com.google.android.systemui.statusbar.notification.dagger.NotificationsGoogleModule;
import com.google.android.systemui.statusbar.notification.row.dagger.NotificationRowGoogleModule;
import com.google.android.systemui.statusbar.policy.GooglePolicyModule;
import com.google.android.systemui.statusbar.policy.SmartRepliesInflationModuleGoogle;
import com.google.android.systemui.theme.BootColorController;
import com.google.android.systemui.theme.ThemeOverlayControllerGoogle;
import com.google.android.systemui.tips.data.repository.SetupWizardRepository;
import com.google.android.systemui.tips.data.repository.SetupWizardRepositoryImpl;
import com.google.android.systemui.tips.domain.interactor.ContextualTipsInteractor;
import com.google.android.systemui.volume.dagger.VolumeGoogleModule;
import com.google.android.systemui.vpn.VpnModule;

import dagger.Binds;
import dagger.Lazy;
import dagger.Module;
import dagger.Provides;
import dagger.multibindings.ClassKey;
import dagger.multibindings.IntoMap;
import dagger.multibindings.IntoSet;
import dagger.multibindings.Multibinds;
import dagger.multibindings.StringKey;

import java.util.Optional;
import java.util.Set;

import javax.inject.Named;

import kotlinx.coroutines.CoroutineDispatcher;

/**
 * A dagger module for injecting default implementations of components of System UI.
 *
 * <p>Variants of SystemUI should make a copy of this, include it in their component, and customize
 * it as needed.
 *
 * <p>This module might alternatively be named `AospSystemUIModule`, `PhoneSystemUIModule`, or
 * `BasicSystemUIModule`.
 *
 * <p>Nothing in the module should be strictly required. Each piece should either be swappable with
 * a different implementation or entirely removable.
 *
 * <p>This is different from {@link SystemUIModule} which should be used for pieces of required
 * SystemUI code that variants of SystemUI _must_ include to function correctly.
 */
@Module(
        includes = {
            AccessibilityModule.class,
            AccessibilityRepositoryModule.class,
            // Replaces AospPolicyModule
            GooglePolicyModule.class,
            AppsDataModule.class,
            // Replaces BatterySaverModule
            BatterySaverGoogleModule.class,
            BrightnessDialogModule.class,
            // Replaces CentralSurfacesModule
            CentralSurfacesModuleGoogle.class,
            // Replaces ClipboardOverlayOverrideModule
            ClipboardOverlayGoogleModule.class,
            CommunalStartableModule.class,
            ConnectingDisplayViewModel.StartableModule.class,
            CoroutineDumperModule.class,
            ImeSwitcherMenuModule.class,
            DisplayPhoneModule.class,
            EmergencyGestureModule.class,
            // Replaces com.android.systemui.navigationbar.gestural.GestureModule
            GestureModule.class,
            HeadsUpModule.class,
            KeyguardModule.class,
            KeyguardBlueprintModule.class,
            KeyguardSectionsModule.class,
            KeyboardTouchpadTutorialModule.class,
            MediaModule.class,
            MediaMuteAwaitConnectionCli.StartableModule.class,
            MultiUserUtilsModule.class,
            NavigationBarControllerModule.class,
            NearbyMediaDevicesManager.StartableModule.class,
            // Replaces NoOpActivityRecognitionModule
            ActivityRecognitionCHREModule.class,
            // Replaces PowerModule
            PowerModuleGoogle.class,
            QSFragmentStartableModule.class,
            // Replaces QSModule, without PanelsModule's DefaultLargeTilesRepository binding
            PanelsModuleBase.class,
            QSModuleBase.class,
            QSPipelineStartableModule.class,
            RearDisplayModule.class,
            RecentsModule.class,
            // Replaces ReferenceNotificationsModule
            NotificationsGoogleModule.class,
            // Replaces PosturingModule
            PosturingModule.class,
            // Replaces ReferenceScreenshotModule
            GoogleScreenshotModule.class,
            // No RotationLockModule: bindRotationLockTileGoogle below replaces its one binding.
            RotationLockNewModule.class,
            // Replaces ScreenCaptureModule
            ScreenCaptureModuleGoogle.class,
            ScreenDecorationsModule.class,
            // Replaces SelectionToolbarModule
            SelectionToolbarGoogleModule.class,
            StatusBarPhoneModule.class,
            SystemActionsModule.class,
            ShadeModule.class,
            StandardLockscreenStartableModule.class,
            // Replaces StartCentralSurfacesModule
            StartCentralSurfacesModuleGoogle.class,
            SceneContainerFrameworkModule.class,
            ScreenAwareLightModeMonitorModule.class,
            SysUICoroutinesModule.class,
            SysUIUnfoldStartableModule.class,
            UnfoldTransitionModule.Startables.class,
            ToastModule.class,
            TopLevelWindowEffectsModule.class,
            TouchpadTutorialModule.class,
            // Replaces VolumeModule
            VolumeGoogleModule.class,
            WallpaperModule.class,
            ShortcutHelperModule.class,
            // Replaces SmartRepliesInflationModule
            SmartRepliesInflationModuleGoogle.class,
            ContextualEducationModule.class,
            ActionCornerModule.class,
            CursorPositionModule.class,
            WirelessConnectedDisplaysModule.class,
            // No QuickActionsAvDataModule: bindVideoChatRepository below replaces its one binding.
            // Google additions
            AmbientCueModule.class,
            AssistGoogleModule.class,
            BatteryChargingTileModule.class,
            BiometricsGoogleModule.class,
            ColumbusModule.class,
            ContextualCursorGoogleModule.class,
            CrossDeviceUnlockModule.class,
            DreamWeatherComplicationModule.class,
            GeminiIntelligenceModule.class,
            GoogleScreenCaptureModule.class,
            KeyguardDataQuickAffordanceGoogleModule.class,
            KeyguardGoogleModule.class,
            LowLightClockDreamModule.class,
            NotificationRowGoogleModule.class,
            SmartspaceGoogleModule.class,
            StatusBarChipsGoogleModule.class,
            VpnModule.class,
        })
public abstract class SystemUIGoogleModule {

    @SysUISingleton
    @Provides
    @Named(LEAK_REPORT_EMAIL_NAME)
    static String provideLeakReportEmail() {
        return "";
    }

    @Binds
    abstract NotificationLockscreenUserManager bindNotificationLockscreenUserManager(
            NotificationLockscreenUserManagerImpl notificationLockscreenUserManager);

    @Provides
    @SysUISingleton
    static SensorPrivacyController provideSensorPrivacyController(
            SensorPrivacyManager sensorPrivacyManager) {
        SensorPrivacyController spC = new SensorPrivacyControllerImpl(sensorPrivacyManager);
        spC.init();
        return spC;
    }

    @Provides
    @SysUISingleton
    static IndividualSensorPrivacyController provideIndividualSensorPrivacyController(
            SensorPrivacyManager sensorPrivacyManager, UserTracker userTracker) {
        IndividualSensorPrivacyController spC =
                new IndividualSensorPrivacyControllerImpl(sensorPrivacyManager, userTracker);
        spC.init();
        return spC;
    }

    /** */
    @Binds
    @SysUISingleton
    public abstract QSFactory bindQSFactory(QSFactoryImpl qsFactoryImpl);

    @Binds
    abstract ControlsTileResourceConfiguration bindControlsTileResourceConfiguration(
            GoogleControlsTileResourceConfigurationImpl impl);

    @Provides
    @SysUISingleton
    @Named(ControlsModule.PACKAGE_SIGNATURE_CHECKER_OPTIONAL)
    static PackageSignatureChecker providePackageSignatureChecker() {
        return PackageSignatureCheckerGoogle.INSTANCE;
    }

    @Provides
    @SysUISingleton
    static Optional<WirelessCharger> provideWirelessCharger(Context context) {
        WirelessChargerImpl wirelessChargerImpl = new WirelessChargerImpl(context);
        return wirelessChargerImpl.initHALInterface()
                ? Optional.of(wirelessChargerImpl)
                : Optional.empty();
    }

    @Binds
    abstract KittSessionStateRepository bindKittSessionStateRepository(
            KittSessionStateRepositoryImpl impl);

    @SysUISingleton
    @Provides
    @Named(ALLOW_NOTIFICATION_LONG_PRESS_NAME)
    static boolean provideAllowNotificationLongPress() {
        return true;
    }

    @Provides
    @SysUISingleton
    static Recents provideRecents(
            Context context,
            RecentsImplementation recentsImplementation,
            CommandQueue commandQueue) {
        return new Recents(context, recentsImplementation, commandQueue);
    }

    @SysUISingleton
    @Provides
    static DeviceProvisionedController provideDeviceProvisionedController(
            DeviceProvisionedControllerImpl deviceProvisionedController) {
        deviceProvisionedController.init();
        return deviceProvisionedController;
    }

    @Provides
    @SysUISingleton
    static FingerprintReEnrollNotification provideFingerprintReEnrollNotification() {
        return new FingerprintReEnrollNotificationGoogle();
    }

    @Provides
    @SysUISingleton
    static FingerprintInteractiveToAuthProvider provideFingerprintInteractiveToAuthProvider(
            @Background CoroutineDispatcher bgDispatcher,
            Context context,
            SecureSettings secureSettings,
            SelectedUserInteractor selectedUserInteractor) {
        // The Google one is for the fingerprint HAL and the defaults of Pixels.
        if (!"Google".equals(Build.MANUFACTURER)) {
            return new FingerprintInteractiveToAuthProviderImpl(
                    bgDispatcher, context, secureSettings, selectedUserInteractor);
        }
        return new FingerprintInteractiveToAuthProviderGoogle(
                bgDispatcher, context, secureSettings, selectedUserInteractor);
    }

    @Binds
    abstract KeyguardIndicationController bindKeyguardIndicationController(
            KeyguardIndicationControllerGoogle keyguardIndicationControllerGoogle);

    @Binds
    abstract KeyguardViewController bindKeyguardViewController(
            StatusBarKeyguardViewManager statusBarKeyguardViewManager);

    @Binds
    abstract NotificationShadeWindowController bindNotificationShadeController(
            NotificationShadeWindowControllerImpl notificationShadeWindowController);

    @Binds
    abstract DozeHost provideDozeHost(DozeServiceHost dozeServiceHost);

    /** */
    @Provides
    @IntoMap
    @Dependencies
    @ClassKey(SysuiStatusBarStateController.class)
    static Set<Class<? extends CoreStartable>> providesStatusBarStateControllerDeps() {
        return Set.of(CentralSurfaces.class);
    }

    @Provides
    @SysUISingleton
    static BcSmartspaceDataPlugin provideBcSmartspaceDataPlugin() {
        return new BcSmartspaceDataProvider();
    }

    @Provides
    @SysUISingleton
    @Named(SmartspaceModule.DATE_SMARTSPACE_DATA_PLUGIN)
    static BcSmartspaceDataPlugin provideDateSmartspaceDataPlugin() {
        return new DateSmartspaceDataProvider();
    }

    @Provides
    @SysUISingleton
    @Named(SmartspaceModule.WEATHER_SMARTSPACE_DATA_PLUGIN)
    static BcSmartspaceDataPlugin provideWeatherSmartspaceDataPlugin() {
        return new WeatherSmartspaceDataProvider();
    }

    @Provides
    @SysUISingleton
    static BcSmartspaceConfigPlugin provideBcSmartspaceConfigPlugin(FeatureFlags featureFlags) {
        return new BcSmartspaceConfigProvider(featureFlags);
    }

    @Binds
    @IntoMap
    @ClassKey(GoogleServices.class)
    abstract CoreStartable bindGoogleServices(GoogleServices googleServices);

    // ??? The startable is injected but never read; whatever used it was removed.
    @Provides
    @IntoMap
    @ClassKey(DesktopHeadsUpAppearanceControllerStartable.class)
    static CoreStartable provideDesktopHeadsUpAppearanceControllerStartable(
            Lazy<DesktopHeadsUpAppearanceControllerStartable> startable) {
        return () -> {};
    }

    @Multibinds
    abstract Set<CoroutineInitializer> coroutineInitializers();

    @Binds
    @IntoMap
    @ClassKey(CoroutineInitializer.class)
    abstract CoreStartable bindCoroutineScopeCoreStartable(CoroutineScopeCoreStartable impl);

    @Binds
    @IntoMap
    @ClassKey(ContextualTipsInteractor.class)
    abstract CoreStartable bindContextualTipsInteractor(ContextualTipsInteractor impl);

    @Binds
    abstract SetupWizardRepository bindSetupWizardRepository(SetupWizardRepositoryImpl impl);

    @Binds
    @IntoMap
    @ClassKey(CoversheetService.class)
    abstract CoreStartable bindCoversheetService(CoversheetService impl);

    @Binds
    @IntoMap
    @ClassKey(DesktopEffectsRepository.class)
    abstract CoreStartable bindDesktopEffectsRepository(DesktopEffectsRepository impl);

    @Binds
    abstract VideoChatRepository bindVideoChatRepository(VideoChatRepositoryImpl impl);

    @Binds
    @IntoMap
    @ClassKey(DisplayCutoutEmulationAdapter.class)
    abstract CoreStartable bindDisplayCutoutEmulationAdapter(DisplayCutoutEmulationAdapter impl);

    @Binds
    @IntoMap
    @ClassKey(ComposeHsvStartable.class)
    abstract CoreStartable bindComposeHsvStartable(ComposeHsvStartable impl);

    @Binds
    @IntoMap
    @ClassKey(SetupWizardStartable.class)
    abstract CoreStartable bindSetupWizardStartable(SetupWizardStartable impl);

    @Binds
    @IntoMap
    @ClassKey(KeyguardSmartspaceStartable.class)
    abstract CoreStartable bindKeyguardSmartspaceStartable(KeyguardSmartspaceStartable startable);

    @Binds
    @IntoMap
    @ClassKey(AmbientIndicationCoreStartable.class)
    abstract CoreStartable bindAmbientIndicationCoreStartable(AmbientIndicationCoreStartable impl);

    @Binds
    @IntoMap
    @ClassKey(NonPixelAmbientIndicationCoreStartable.class)
    abstract CoreStartable bindNonPixelAmbientIndicationCoreStartable(
            NonPixelAmbientIndicationCoreStartable impl);

    @Binds
    @IntoMap
    @ClassKey(AndroidAutoAodSuppressionStartable.class)
    abstract CoreStartable bindAndroidAutoAodSuppressionStartable(
            AndroidAutoAodSuppressionStartable impl);

    @Binds
    @Named(KeyguardSectionsModule.KEYGUARD_AMBIENT_INDICATION_AREA_SECTION)
    abstract KeyguardSection bindDefaultAmbientIndicationAreaSection(
            DefaultAmbientIndicationAreaSection impl);

    @Binds
    @IntoSet
    abstract LockscreenElementProvider bindGoogleAmbientIndicationElementProvider(
            GoogleAmbientIndicationElementProvider impl);

    @Binds
    @Named(KeyguardSectionsModule.KEYGUARD_BATTERY_CHARGING_SECTION)
    abstract KeyguardSection bindBatteryChargingPopupMenuSection(
            BatteryChargingPopupMenuSection impl);

    @Binds
    @IntoSet
    abstract LockscreenElementProvider bindBatteryChargingElementProvider(
            BatteryChargingElementProvider impl);

    @Binds
    abstract ThemeOverlayController bindThemeOverlayController(ThemeOverlayControllerGoogle impl);

    @Binds
    @IntoMap
    @ClassKey(BootColorController.class)
    abstract CoreStartable bindBootColorController(BootColorController impl);

    @Binds
    abstract ClockAssetManager bindClockAssetManager(GoogleClockAssetManager impl);

    @Provides
    @SysUISingleton
    static IThermalService provideIThermalService() {
        return IThermalService.Stub.asInterface(ServiceManager.getService("thermalservice"));
    }

    @Provides
    @SysUISingleton
    static Optional<UsbManager> provideUsbManager(Context context) {
        return Optional.ofNullable(context.getSystemService(UsbManager.class));
    }

    @Provides
    @SysUISingleton
    static Optional<ReverseWirelessCharger> provideReverseWirelessCharger(Context context) {
        // ??? The name is unused and R8 dropped the one stock passes; Settings passes
        // "settings_callback".
        return context.getResources().getBoolean(R.bool.config_wlc_support_enabled)
                ? Optional.of(new ReverseWirelessCharger(context, "systemui_callback"))
                : Optional.empty();
    }

    @Binds
    @IntoMap
    @StringKey(ReverseChargingTile.TILE_SPEC)
    abstract QSTileImpl<?> bindReverseChargingTile(ReverseChargingTile tile);

    @Provides
    @IntoMap
    @StringKey(ReverseChargingTile.TILE_SPEC)
    static QSTileConfig provideReverseChargingTileConfig(QsEventLogger uiEventLogger) {
        return new QSTileConfig(
                TileSpec.create(ReverseChargingTile.TILE_SPEC),
                new QSTileUIConfig.Resource(
                        R.drawable.qs_battery_share_icon_off, R.string.reverse_charging_title),
                uiEventLogger.getNewInstanceId(),
                TileCategory.UTILITIES);
    }

    @Binds
    abstract DefaultLargeTilesRepository bindDefaultLargeTilesRepository(
            DefaultLargeTilesRepositoryGoogleImpl impl);

    @Binds
    @IntoMap
    @StringKey(OverlayToggleTile.TILE_SPEC)
    abstract QSTileImpl<?> bindOverlayToggleTile(OverlayToggleTile tile);

    // Replaces RotationLockModule's RotationLockTile; the tile config and view model still come
    // from RotationLockNewModule.
    @Binds
    @IntoMap
    @StringKey(RotationLockTile.TILE_SPEC)
    abstract QSTileImpl<?> bindRotationLockTileGoogle(RotationLockTileGoogle tile);

    @Binds
    @IntoSet
    abstract AutoAddable bindReverseChargingAutoAddable(ReverseChargingAutoAddable impl);

    @Binds
    @IntoMap
    @ClassKey(LauncherTileService.class)
    abstract Service bindLauncherTileService(LauncherTileService service);
}
