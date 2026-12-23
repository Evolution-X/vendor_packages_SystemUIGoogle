/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.google.android.systemui.ambientmusic;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.PendingIntent;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Animatable2;
import android.graphics.drawable.AnimatedVectorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;
import android.graphics.drawable.LayerDrawable;
import android.media.MediaMetadata;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.os.PowerManager;
import android.os.Trace;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.Log;
import android.util.LruCache;
import android.util.MathUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.constraintlayout.widget.ConstraintSet;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringForce;

import com.android.app.animation.Interpolators;
import com.android.keyguard.KeyguardUpdateMonitor;
import com.android.systemui.AutoReinflateContainer;
import com.android.systemui.Dependency;
import com.android.systemui.doze.DozeReceiver;
import com.android.systemui.graphics.ImageLoader;
import com.android.systemui.media.NotificationMediaManager;
import com.android.systemui.media.remedia.data.model.MediaDataUtils;
import com.android.systemui.monet.ColorScheme;
import com.android.systemui.plugins.ActivityStarter;
import com.android.systemui.plugins.BcSmartspaceDataPlugin;
import com.android.systemui.plugins.FalsingManager;
import com.android.systemui.plugins.statusbar.StatusBarStateController;
import com.android.systemui.power.domain.interactor.PowerInteractor;
import com.android.systemui.statusbar.StatusBarState;
import com.android.systemui.util.concurrency.DelayableExecutor;
import com.android.systemui.util.wakelock.DelayedWakeLock;
import com.android.systemui.util.wakelock.WakeLock;

import com.google.android.systemui.keyguard.shared.ExpandedIndicationData;
import com.google.android.systemui.keyguard.shared.ExtendedIndication;
import com.google.android.systemui.res.R;

import kotlin.Unit;
import kotlin.jvm.functions.Function4;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class AmbientIndicationContainer extends AutoReinflateContainer
        implements DozeReceiver,
                StatusBarStateController.StateListener,
                NotificationMediaManager.MediaListener,
                BcSmartspaceDataPlugin.SmartspaceTargetListener {
    private static final String TAG = "AmbientIndication";

    private ActivityStarter mActivityStarter;
    private Drawable mAmbientIconOverride;
    private LinearLayout mAmbientIndicationActionContainer;
    private LinearLayout mAmbientIndicationCollapsedContainer;
    private ConstraintLayout mAmbientIndicationContainer;
    private ImageView mAmbientIndicationContainerBackground;
    private FrameLayout mAmbientIndicationExtendedContainer;
    private int mAmbientIndicationIconSize;
    private LinearLayout mAmbientIndicationInfoContainer;
    private FrameLayout mAmbientIndicationLikeContainer;
    private ImageView mAmbientIndicationLikeIcon;
    private FrameLayout mAmbientIndicationPlayContainer;
    private ImageView mAmbientIndicationPlayIcon;
    private FrameLayout mAmbientIndicationTextContainer;
    private FrameLayout mAmbientIndicationWrapperContainer;
    private Drawable mAmbientMusicAnimation;
    private Drawable mAmbientMusicNoteIcon;
    private int mAmbientMusicNoteIconIconSize;
    private CharSequence mAmbientMusicText;
    private boolean mAmbientSkipUnlock;
    private int mAnimationState;
    private Executor mBackgroundExecutor;
    private Uri mCurrentLoadedAlbumArtUri;
    private Typeface mDefaultTypeface;
    private DelayedWakeLock.Factory mDelayedWakeLockFactory;
    private ImageView mDockedTopIcon;
    private boolean mDozing;
    private final boolean mEnabledExtendedInteraction;
    private ExtendedIndication mExtendedIndication;
    private FalsingManager mFalsingManager;
    private PendingIntent mFavoritingIntent;
    private final Handler mHandler;
    private final Rect mIconBounds;
    private String mIconDescription;
    private int mIconOverride;
    private ImageView mIconView;
    private ImageLoader mImageLoader;
    private int mIndicationTextMode;
    private boolean mIsCurrentlyInExpandedState;
    private KeyguardUpdateMonitor mKeyguardUpdateMonitor;
    private DelayableExecutor mMainDelayableExecutor;
    private int mMediaPlaybackState;
    private final LruCache<String, Drawable> mMusicAppIconCache;
    private PendingIntent mOpenIntent;
    private PowerInteractor mPowerInteractor;
    private LinearLayout mRealTextSet;
    private Drawable mReverseChargingAnimation;
    private CharSequence mReverseChargingMessage;
    private boolean mShowingLyrics;
    private int mStatusBarState;
    private LinearLayout mTempTextSet;
    private TextView mTempTextView;
    private TextView mTempTextViewExtended;
    private int mTextColor;
    private ValueAnimator mTextColorAnimator;
    private TextView mTextView;
    private TextView mTextViewExtended;
    private boolean mUsingExtendedIndication;
    private WakeLock mWakeLock;
    private CharSequence mWirelessChargingMessage;

    public AmbientIndicationContainer(Context context, AttributeSet attrs) {
        super(context, attrs);
        mAnimationState = 0;
        mIconBounds = new Rect();
        mIconOverride = -1;
        mHandler = new Handler(Looper.getMainLooper());
        mMusicAppIconCache = new LruCache<>(5);
        mEnabledExtendedInteraction = true;
    }

    public static void sendBroadcastWithoutDismissingKeyguard(PendingIntent pendingIntent) {
        if (pendingIntent.isActivity()) {
            return;
        }
        try {
            pendingIntent.send();
        } catch (PendingIntent.CanceledException e) {
            Log.w(TAG, "Sending intent failed: " + e);
        }
    }

    public static void setEllipsisStateForTextView(
            TextView textView, int maxWidth, TextUtils.TruncateAt truncateAt) {
        textView.setMaxWidth(maxWidth);
        textView.setEllipsize(truncateAt);
        textView.setSelected(truncateAt == TextUtils.TruncateAt.MARQUEE);
    }

    public static void updateContainerAccessibility(
            View view, boolean isImportant, CharSequence description) {
        view.setImportantForAccessibility(
                isImportant
                        ? View.IMPORTANT_FOR_ACCESSIBILITY_YES
                        : View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        view.setContentDescription(isImportant ? description : null);
    }

    public void initializeView(
            PowerInteractor powerInteractor,
            KeyguardUpdateMonitor keyguardUpdateMonitor,
            ActivityStarter activityStarter,
            DelayedWakeLock.Factory delayedWakeLockFactory,
            FalsingManager falsingManager,
            DelayableExecutor mainDelayableExecutor,
            Executor backgroundExecutor,
            ImageLoader imageLoader) {
        mPowerInteractor = powerInteractor;
        mKeyguardUpdateMonitor = keyguardUpdateMonitor;
        mActivityStarter = activityStarter;
        mDelayedWakeLockFactory = delayedWakeLockFactory;
        mFalsingManager = falsingManager;
        mMainDelayableExecutor = mainDelayableExecutor;
        mBackgroundExecutor = backgroundExecutor;
        mWakeLock = createWakeLock();
        mImageLoader = imageLoader;
        mUsingExtendedIndication = false;
        mCurrentLoadedAlbumArtUri = null;
        addInflateListener(v -> {
            mTextView = findViewById(R.id.ambient_indication_text);
            mIconView = findViewById(R.id.ambient_indication_icon);
            mAmbientIndicationContainer = findViewById(R.id.ambient_indication);
            mAmbientIndicationInfoContainer = findViewById(R.id.ambient_indication_info_container);
            mDockedTopIcon = findViewById(R.id.docked_top_icon);
            mAmbientIndicationContainerBackground =
                    findViewById(R.id.ambient_indication_container_background);
            mAmbientIndicationWrapperContainer =
                    findViewById(R.id.ambient_indication_wrapper_container);
            mAmbientIndicationExtendedContainer =
                    findViewById(R.id.ambient_indication_extended_container);

            if (mEnabledExtendedInteraction) {
                FrameLayout wrapperContainer = mAmbientIndicationWrapperContainer;
                wrapperContainer.post(() -> applyRoundedOutline(wrapperContainer, 32));
                ImageView iconView = mIconView;
                iconView.post(() -> applyRoundedOutline(iconView, 12));
            }

            mAmbientIndicationCollapsedContainer =
                    findViewById(R.id.ambient_indication_collapsed_container);
            mAmbientIndicationTextContainer = findViewById(R.id.ambient_indication_text_container);
            mAmbientIndicationActionContainer =
                    findViewById(R.id.ambient_indication_action_container);
            mTextViewExtended = findViewById(R.id.ambient_indication_text_extended);
            mAmbientIndicationLikeContainer = findViewById(R.id.ambient_indication_like_container);
            mAmbientIndicationPlayContainer = findViewById(R.id.ambient_indication_play_container);
            mAmbientIndicationLikeIcon = findViewById(R.id.ambient_indication_like_icon);
            mAmbientIndicationPlayIcon = findViewById(R.id.ambient_indication_play_icon);
            mRealTextSet = findViewById(R.id.text_set_real);
            mTempTextSet = findViewById(R.id.text_set_temp);
            mTempTextView = findViewById(R.id.ambient_indication_text_temp);
            mTempTextViewExtended = findViewById(R.id.ambient_indication_text_extended_temp);

            ConstraintSet constraintSet = new ConstraintSet();
            if (mKeyguardUpdateMonitor.isUdfpsSupported()) {
                constraintSet.load(getContext(), R.xml.ambient_indication_inner_downwards);
            } else {
                constraintSet.load(getContext(), R.xml.ambient_indication_inner_upwards);
            }
            if (mEnabledExtendedInteraction && mDockedTopIcon.getVisibility() == View.GONE) {
                constraintSet.clear(R.id.ambient_indication_info_container, ConstraintSet.TOP);
                constraintSet.clear(R.id.ambient_indication_info_container, ConstraintSet.BOTTOM);
                constraintSet.connect(
                        R.id.ambient_indication_info_container,
                        ConstraintSet.TOP,
                        R.id.ambient_indication,
                        ConstraintSet.TOP);
                constraintSet.connect(
                        R.id.ambient_indication_info_container,
                        ConstraintSet.BOTTOM,
                        R.id.ambient_indication,
                        ConstraintSet.BOTTOM);
            }
            constraintSet.applyTo(mAmbientIndicationContainer);

            mAmbientMusicAnimation = null;
            mAmbientMusicNoteIcon = null;
            mReverseChargingAnimation = null;
            mTextColor = mTextView.getCurrentTextColor();
            mAmbientIndicationIconSize =
                    getResources().getDimensionPixelSize(R.dimen.ambient_indication_icon_size);
            mAmbientMusicNoteIconIconSize =
                    getResources().getDimensionPixelSize(R.dimen.ambient_indication_note_icon_size);
            if (mEnabledExtendedInteraction) {
                Configuration configuration = getContext().getResources().getConfiguration();
                updateContainerWidthOnFoldableDevice(
                        configuration.screenWidthDp, configuration.smallestScreenWidthDp);
            }
            mDefaultTypeface = mTextView.getTypeface();
            mTextView.setEnabled(!mDozing);
            mIsCurrentlyInExpandedState = false;
            updateColors();
            updatePill();

            mTextView.setOnClickListener(view -> onTextClick());
            mTempTextView.setOnClickListener(view -> onTextClick());
            mIconView.setOnClickListener(view -> onIconClick());

            if (mEnabledExtendedInteraction) {
                mAmbientIndicationCollapsedContainer.setAccessibilityDelegate(
                        new View.AccessibilityDelegate() {
                            @Override
                            public void onInitializeAccessibilityNodeInfo(
                                    View host, AccessibilityNodeInfo info) {
                                super.onInitializeAccessibilityNodeInfo(host, info);
                                info.removeAction(
                                        AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
                                info.addAction(
                                        new AccessibilityNodeInfo.AccessibilityAction(
                                                AccessibilityNodeInfo.ACTION_CLICK,
                                                getResources()
                                                        .getString(
                                                                R.string
                                                                        .accessibility_action_expand)));
                            }
                        });
                mAmbientIndicationCollapsedContainer.setOnClickListener(view -> onWrapperClick());
                mAmbientIndicationPlayContainer.setOnClickListener(view -> onDmpPlayClick());
                mAmbientIndicationLikeContainer.setOnClickListener(view -> onIconClick());
                mAmbientIndicationExtendedContainer.setOnClickListener(
                        view -> onExtendedContainerClick());
            }
        });
    }

    // ??? name: R8 inlined this into the posted lambda; only the anonymous
    // AmbientIndicationContainer$2 outline provider survives.
    private void applyRoundedOutline(View view, int radiusDp) {
        float radiusPx = getPixelsFromDp(radiusDp);
        view.setOutlineProvider(
                new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View v, Outline outline) {
                        outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radiusPx);
                    }
                });
        view.setClipToOutline(true);
    }

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        StatusBarStateController statusBarStateController =
                Dependency.get(StatusBarStateController.class);
        statusBarStateController.addCallback(this);
        mStatusBarState = statusBarStateController.getState();
        Dependency.get(NotificationMediaManager.class).addCallback(this);
    }

    @Override
    public void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        Dependency.get(StatusBarStateController.class).removeCallback(this);
        Dependency.get(NotificationMediaManager.class).removeCallback(this);
        mMediaPlaybackState = 0;
    }

    public void setReverseChargingMessage(CharSequence reverseChargingMessage) {
        if (!Objects.equals(mReverseChargingMessage, reverseChargingMessage)
                || mWirelessChargingMessage != null) {
            mWirelessChargingMessage = null;
            mReverseChargingMessage = reverseChargingMessage;
            updatePill();
        }
    }

    public void setWirelessChargingMessage(CharSequence wirelessChargingMessage) {
        if (!Objects.equals(mWirelessChargingMessage, wirelessChargingMessage)
                || mReverseChargingMessage != null) {
            mWirelessChargingMessage = wirelessChargingMessage;
            mReverseChargingMessage = null;
            updatePill();
        }
    }

    public void setShowingLyrics(boolean showingLyrics) {
        mShowingLyrics = showingLyrics;
    }

    @Override
    public void onDozingChanged(boolean isDozing) {
        mDozing = isDozing;
        updateRootVisibility();
        if (mUsingExtendedIndication && mAmbientIndicationExtendedContainer != null) {
            mAmbientIndicationExtendedContainer.setEnabled(!isDozing);
            updateColors();
            return;
        }
        if (mTextView != null) {
            mTextView.setEnabled(!isDozing);
            updateColors();
        }
    }

    @Override
    public void dozeTimeTick() {
        updatePill();
    }

    @Override
    public void onStateChanged(int state) {
        mStatusBarState = state;
        updateRootVisibility();
    }

    /** An empty container still takes up space on the lockscreen, so collapse it. */
    private void updateRootVisibility() {
        boolean hasContent =
                mAmbientMusicText != null
                        || !TextUtils.isEmpty(mReverseChargingMessage)
                        || !TextUtils.isEmpty(mWirelessChargingMessage);
        if (mStatusBarState != StatusBarState.KEYGUARD) {
            setVisibility(View.INVISIBLE);
        } else {
            setVisibility(hasContent ? View.VISIBLE : View.GONE);
        }
    }

    @Override
    public void onPrimaryMetadataOrStateChanged(MediaMetadata metadata, int state) {
        if (mMediaPlaybackState != state) {
            mMediaPlaybackState = state;
            // Playback clears a recognition result, but lyrics are shown because of it.
            if (MediaDataUtils.isPlayingState(state) && !mShowingLyrics) {
                setAmbientMusic(null, null, null, 0, false, null, null);
            }
        }
    }

    @Override
    public void onSmartspaceTargetsUpdated(List<? extends Parcelable> targets) {}

    public void onTextClick() {
        if ((mFalsingManager == null || !mFalsingManager.isFalseTap(FalsingManager.LOW_PENALTY))
                && mOpenIntent != null) {
            mPowerInteractor.wakeUpIfDozing(
                    "AMBIENT_MUSIC_CLICK", PowerManager.WAKE_REASON_GESTURE);
            if (mAmbientSkipUnlock && mOpenIntent.isBroadcast()) {
                sendBroadcastWithoutDismissingKeyguard(mOpenIntent);
            } else {
                mActivityStarter.startPendingIntentDismissingKeyguard(mOpenIntent);
            }
        }
    }

    private void onIconClick() {
        if (mFalsingManager == null || !mFalsingManager.isFalseTap(FalsingManager.LOW_PENALTY)) {
            if (mUsingExtendedIndication
                    && !mIsCurrentlyInExpandedState
                    && isExtendedIndicationRecognitionResult()) {
                return;
            }
            if (mFavoritingIntent == null) {
                onTextClick();
            } else {
                mPowerInteractor.wakeUpIfDozing(
                        "AMBIENT_MUSIC_CLICK", PowerManager.WAKE_REASON_GESTURE);
                sendBroadcastWithoutDismissingKeyguard(mFavoritingIntent);
            }
        }
    }

    private void onWrapperClick() {
        if ((mFalsingManager == null || !mFalsingManager.isFalseTap(FalsingManager.LOW_PENALTY))
                && mUsingExtendedIndication) {
            if (!mIsCurrentlyInExpandedState) {
                if (mExtendedIndication.expandedIndicationData != null) {
                    performExpandAnimation();
                    return;
                }
                PendingIntent expandIntent = mExtendedIndication.expandIntent;
                if (expandIntent != null) {
                    mPowerInteractor.wakeUpIfDozing(
                            "AMBIENT_MUSIC_CLICK", PowerManager.WAKE_REASON_GESTURE);
                    sendBroadcastWithoutDismissingKeyguard(expandIntent);
                    return;
                }
                onTextClick();
            } else {
                onTextClick();
            }
        }
    }

    private void onDmpPlayClick() {
        if ((mFalsingManager == null || !mFalsingManager.isFalseTap(FalsingManager.LOW_PENALTY))
                && mIsCurrentlyInExpandedState) {
            PendingIntent dmpIntent = mExtendedIndication.expandedIndicationData.dmpIntent;
            if (dmpIntent != null) {
                mPowerInteractor.wakeUpIfDozing(
                        "AMBIENT_MUSIC_CLICK", PowerManager.WAKE_REASON_GESTURE);
                mActivityStarter.startPendingIntentDismissingKeyguard(dmpIntent);
            }
        }
    }

    private void onExtendedContainerClick() {
        if (mIsCurrentlyInExpandedState) {
            onTextClick();
        }
    }

    public void setAmbientMusic(
            CharSequence text,
            PendingIntent openIntent,
            PendingIntent favoritingIntent,
            int iconOverride,
            boolean skipUnlock,
            String iconDescription,
            ExtendedIndication extendedIndication) {
        if (Objects.equals(mAmbientMusicText, text)
                && Objects.equals(mOpenIntent, openIntent)
                && Objects.equals(mFavoritingIntent, favoritingIntent)
                && mIconOverride == iconOverride
                && Objects.equals(mIconDescription, iconDescription)
                && mAmbientSkipUnlock == skipUnlock
                && Objects.equals(mExtendedIndication, extendedIndication)) {
            return;
        }
        boolean hasExpandedData =
                extendedIndication != null && extendedIndication.expandedIndicationData != null;
        if (mIsCurrentlyInExpandedState
                && TextUtils.equals(mAmbientMusicText, text)
                && !hasExpandedData) {
            return;
        }
        mAmbientMusicText = text;
        mOpenIntent = openIntent;
        mFavoritingIntent = favoritingIntent;
        mAmbientSkipUnlock = skipUnlock;
        mIconOverride = iconOverride;
        mIconDescription = iconDescription;
        mExtendedIndication = extendedIndication;
        mUsingExtendedIndication = extendedIndication != null && mEnabledExtendedInteraction;

        Context context = getContext();
        Drawable drawable = null;
        if (!isExtendedIndicationRecognitionResult()) {
            switch (iconOverride) {
                case 1:
                    drawable = context.getDrawable(R.drawable.ic_music_search);
                    break;
                case 3:
                    drawable = context.getDrawable(R.drawable.ic_music_not_found);
                    if (mUsingExtendedIndication) {
                        drawable = context.getDrawable(R.drawable.ic_now_playing_music_off);
                    }
                    break;
                case 4:
                    drawable = context.getDrawable(R.drawable.ic_cloud_off);
                    break;
                case 5:
                    drawable = context.getDrawable(R.drawable.ic_favorite);
                    break;
                case 6:
                    drawable = context.getDrawable(R.drawable.ic_favorite_border);
                    break;
                case 7:
                    drawable = context.getDrawable(R.drawable.ic_error);
                    break;
                case 8:
                    drawable = context.getDrawable(R.drawable.ic_favorite_note);
                    break;
            }
        }
        mAmbientIconOverride = drawable;
        updatePill();
    }

    public void updatePill() {
        if (mTextView == null) {
            return;
        }

        int previousMode = mIndicationTextMode;
        mIndicationTextMode = 1;
        CharSequence text = mAmbientMusicText;
        boolean textCurrentlyVisible = mTextView.getVisibility() == View.VISIBLE;
        boolean textIsEmptyNonNull = mAmbientMusicText != null && mAmbientMusicText.length() == 0;

        mTextView.setClickable(mOpenIntent != null && !isExtendedIndicationRecognitionResult());
        mIconView.setClickable(
                (mFavoritingIntent != null || mOpenIntent != null)
                        && !isExtendedIndicationRecognitionResult());

        Drawable icon;
        boolean textIsEmpty;
        if (!TextUtils.isEmpty(mReverseChargingMessage)) {
            mIndicationTextMode = 2;
            text = mReverseChargingMessage;
            if (mReverseChargingAnimation == null) {
                mReverseChargingAnimation =
                        getContext().getDrawable(R.anim.reverse_charging_animation);
            }
            icon = mReverseChargingAnimation;
            mTextView.setClickable(false);
            mIconView.setClickable(false);
            mUsingExtendedIndication = false;
            textIsEmpty = false;
        } else if (!TextUtils.isEmpty(mWirelessChargingMessage)) {
            mIndicationTextMode = 3;
            text = mWirelessChargingMessage;
            mTextView.setClickable(false);
            mIconView.setClickable(false);
            mUsingExtendedIndication = false;
            icon = null;
            textIsEmpty = false;
        } else if (!TextUtils.isEmpty(text) || textIsEmptyNonNull) {
            icon = mAmbientIconOverride;
            if (icon == null) {
                if (textCurrentlyVisible) {
                    icon = getAmbientMusicNoteIcon();
                } else {
                    if (mAmbientMusicAnimation == null) {
                        mAmbientMusicAnimation =
                                getContext().getDrawable(R.anim.audioanim_animation);
                    }
                    icon = mAmbientMusicAnimation;
                }
                if (mUsingExtendedIndication) {
                    icon = getAmbientMusicNoteIcon();
                }
            }
            textIsEmpty = textIsEmptyNonNull;
        } else {
            icon = null;
            textIsEmpty = textIsEmptyNonNull;
        }

        if (mEnabledExtendedInteraction) {
            mAmbientIndicationExtendedContainer.post(this::updateTextEllipsizing);
        }

        if (isExtendedIndicationRecognitionResult()) {
            text = mExtendedIndication.songTitle;
        }
        CharSequence artistText =
                isExtendedIndicationRecognitionResult() ? mExtendedIndication.artistName : null;

        mTextView.setTypeface(
                mDefaultTypeface, mUsingExtendedIndication ? Typeface.BOLD : Typeface.NORMAL);
        mTempTextView.setTypeface(mTextView.getTypeface(), Typeface.BOLD);

        Drawable finalIcon;
        if (icon != null) {
            mIconBounds.set(0, 0, icon.getIntrinsicWidth(), icon.getIntrinsicHeight());
            int iconSize =
                    icon == mAmbientMusicNoteIcon
                            ? mAmbientMusicNoteIconIconSize
                            : mAmbientIndicationIconSize;
            if (mUsingExtendedIndication) {
                iconSize = mAmbientIndicationIconSize;
            }
            MathUtils.fitRect(mIconBounds, iconSize);
            finalIcon =
                    new DrawableWrapper(icon) {
                        @Override
                        public int getIntrinsicHeight() {
                            return mIconBounds.height();
                        }

                        @Override
                        public int getIntrinsicWidth() {
                            return mIconBounds.width();
                        }
                    };
            int endPadding =
                    !TextUtils.isEmpty(text)
                            ? (int) (getResources().getDisplayMetrics().density * 24.0f)
                            : 0;
            if (!mUsingExtendedIndication) {
                mTextView.setPaddingRelative(
                        mTextView.getPaddingStart(),
                        mTextView.getPaddingTop(),
                        endPadding,
                        mTextView.getPaddingBottom());
            }
        } else {
            if (!mUsingExtendedIndication) {
                mTextView.setPaddingRelative(
                        mTextView.getPaddingStart(),
                        mTextView.getPaddingTop(),
                        0,
                        mTextView.getPaddingBottom());
            }
            finalIcon = icon;
        }

        if (!mIsCurrentlyInExpandedState) {
            mIconView.setImageDrawable(finalIcon);
        }
        if (mUsingExtendedIndication
                && finalIcon != null
                && mAmbientIndicationContainerBackground.getDrawable() == null) {
            finalIcon.setAlpha(255);
        }

        boolean hasContent = !TextUtils.isEmpty(text) || textIsEmpty;
        int contentVisibility = hasContent ? View.VISIBLE : View.GONE;
        mTextView.setVisibility(contentVisibility);
        if (icon == null) {
            mIconView.setVisibility(View.GONE);
        } else {
            mIconView.setVisibility(contentVisibility);
        }
        mAmbientIndicationWrapperContainer.setVisibility(contentVisibility);
        mTextViewExtended.setVisibility(
                hasContent
                                && isExtendedIndicationRecognitionResult()
                                && !TextUtils.isEmpty(mExtendedIndication.artistName)
                        ? View.VISIBLE
                        : View.GONE);
        mAmbientIndicationTextContainer.setVisibility(
                TextUtils.isEmpty(text) ? View.GONE : View.VISIBLE);
        updateRootVisibility();

        if (!mIsCurrentlyInExpandedState
                && isExtendedIndicationRecognitionResult()
                && !isExtendedIndicationToBeExpanded()
                && textCurrentlyVisible
                && !TextUtils.equals(mTextView.getText(), mExtendedIndication.songTitle)) {
            CharSequence newSong = mExtendedIndication.songTitle;
            CharSequence newArtist = mExtendedIndication.artistName;
            setContentDescriptionForOuterContainer();
            int realSetWidth = mRealTextSet.getWidth();
            mTempTextView.setText(newSong);
            mTempTextViewExtended.setText(newArtist);
            mTempTextSet.measure(
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int measuredWidth = mTempTextSet.getMeasuredWidth();
            mTempTextView.setText(null);
            mTempTextViewExtended.setText(null);
            runSongChangeSlideAnimation(measuredWidth, realSetWidth, newSong, newArtist);
            return;
        }

        if (!mUsingExtendedIndication || !mExtendedIndication.isSongSearching) {
            // The searching state hides this container and relies on a delayed animation to
            // bring it back. Make sure leaving that state never leaves it invisible.
            mAmbientIndicationCollapsedContainer.setAlpha(1.0f);
            mAmbientIndicationCollapsedContainer.setTranslationY(0.0f);
        }

        if (mUsingExtendedIndication && mExtendedIndication.isSongSearching) {
            mIconView.setImageDrawable(
                    getContext().getDrawable(R.drawable.avd_nowplaying_searching));
            Drawable searchingIcon = mIconView.getDrawable();
            setContentDescriptionForOuterContainer();
            if (searchingIcon instanceof AnimatedVectorDrawable) {
                AnimatedVectorDrawable searchingAnimation = (AnimatedVectorDrawable) searchingIcon;
                searchingAnimation.registerAnimationCallback(
                        new Animatable2.AnimationCallback() {
                            @Override
                            public void onAnimationEnd(Drawable drawable) {
                                if (mIconView.getDrawable() == drawable) {
                                    searchingAnimation.start();
                                }
                            }
                        });
                searchingAnimation.start();
            }
            if (!mIsCurrentlyInExpandedState) {
                mTextView.setText(text);
                AmbientIndicationAnimationHelper.INSTANCE.performSongSearchingAnimation(
                        mAmbientIndicationCollapsedContainer,
                        getResources()
                                .getDimensionPixelSize(
                                        R.dimen
                                                .ambient_indication_song_searching_animation_translation_y),
                        mMainDelayableExecutor);
                return;
            }
        }

        mTextView.setText(text);
        mTextViewExtended.setText(artistText);

        if (mUsingExtendedIndication && hasContent && isExtendedIndicationRecognitionResult()) {
            ExpandedIndicationData expandedIndicationData =
                    mExtendedIndication.expandedIndicationData;
            if (!mIsCurrentlyInExpandedState && isExtendedIndicationToBeExpanded()) {
                performExpandAnimation();
            } else if (mIsCurrentlyInExpandedState && isExtendedIndicationToBeExpanded()) {
                updateIcons();
                Uri newAlbumArtUri = expandedIndicationData.albumArtUri;
                if (newAlbumArtUri != null
                        && (mCurrentLoadedAlbumArtUri == null
                                || !mCurrentLoadedAlbumArtUri
                                        .toString()
                                        .equals(newAlbumArtUri.toString()))) {
                    mMainDelayableExecutor.executeDelayed(this::bindArtworkAndColors, 800L);
                }
            } else if (!mIsCurrentlyInExpandedState || isExtendedIndicationToBeExpanded()) {
                adjustTextContainerPadding();
            } else {
                performCollapseAnimation();
            }
        } else {
            restoreToCollapsedState();
        }

        setContentDescriptionForOuterContainer();
        if (mIsCurrentlyInExpandedState) {
            return;
        }

        if (!hasContent) {
            mTextView.animate().cancel();
            if (icon instanceof AnimatedVectorDrawable) {
                ((AnimatedVectorDrawable) icon).reset();
            }
            mHandler.post(mWakeLock.wrap(() -> {}));
            return;
        }

        if (textCurrentlyVisible) {
            if (previousMode == mIndicationTextMode) {
                mHandler.post(mWakeLock.wrap(() -> {}));
            } else if (icon instanceof AnimatedVectorDrawable) {
                mWakeLock.acquire("AmbientIndication");
                ((AnimatedVectorDrawable) icon).start();
                mWakeLock.release("AmbientIndication");
            }
            return;
        }

        if (mUsingExtendedIndication && isExtendedIndicationRecognitionResult()) {
            Trace.beginAsyncSection("first_recognition_animation", 1);
            float translationY =
                    getResources()
                            .getDimension(
                                    R.dimen
                                            .ambient_indication_first_recognition_animation_translation_y);
            AmbientIndicationAnimationHelper.INSTANCE.performFirstRecognitionAnimation(
                    mAmbientIndicationExtendedContainer, translationY);
            return;
        }

        mWakeLock.acquire("AmbientIndication");
        if (icon instanceof AnimatedVectorDrawable) {
            ((AnimatedVectorDrawable) icon).start();
        }
        mTextView.setTranslationY(mTextView.getHeight() / 2);
        mTextView.setAlpha(0.0f);
        mTextView
                .animate()
                .alpha(1.0f)
                .translationY(0.0f)
                .setDuration(100L)
                .setListener(
                        new AnimatorListenerAdapter() {
                            @Override
                            public void onAnimationEnd(Animator animation) {
                                mWakeLock.release("AmbientIndication");
                                mTextView.animate().setListener(null);
                            }
                        })
                .setInterpolator(Interpolators.DECELERATE_QUINT)
                .start();
    }

    private void updateTextEllipsizing() {
        int maxWidth =
                mAmbientIndicationExtendedContainer.getWidth()
                        - getResources()
                                .getDimensionPixelSize(
                                        R.dimen
                                                .ambient_indication_extended_container_non_text_width);
        TextUtils.TruncateAt truncateAt;
        if (mIndicationTextMode == 1 && isExtendedIndicationRecognitionResult()) {
            truncateAt = TextUtils.TruncateAt.MARQUEE;
        } else {
            maxWidth = Integer.MAX_VALUE;
            truncateAt = null;
        }
        setEllipsisStateForTextView(mTextView, maxWidth, truncateAt);
        setEllipsisStateForTextView(mTextViewExtended, maxWidth, truncateAt);
        setEllipsisStateForTextView(mTempTextView, maxWidth, truncateAt);
        setEllipsisStateForTextView(mTempTextViewExtended, maxWidth, truncateAt);
    }

    private void runSongChangeSlideAnimation(
            int newWidth, int oldWidth, CharSequence newSong, CharSequence newArtist) {
        AmbientIndicationAnimationUtils.animateTranslationX(
                mAmbientIndicationCollapsedContainer,
                (oldWidth - newWidth) / 2.0f,
                null,
                () ->
                        mHandler.post(
                                mWakeLock.wrap(() ->
                                        runSongChangeContentSlide(
                                                newWidth, oldWidth, newSong, newArtist))),
                AmbientIndicationAnimationUtils.defaultSpatialSpec);
    }

    private void runSongChangeContentSlide(
            int newWidth, int oldWidth, CharSequence newSong, CharSequence newArtist) {
        if (newWidth > oldWidth) {
            mRealTextSet.getLayoutParams().width = newWidth;
            mAmbientIndicationCollapsedContainer.setTranslationX(0.0f);
        }
        AmbientIndicationAnimationHelper.INSTANCE.runSongChangeContentSlide(
                mRealTextSet,
                mTextViewExtended,
                mTextView,
                mTempTextSet,
                mTempTextViewExtended,
                mTempTextView,
                getResources()
                        .getDimension(
                                R.dimen.ambient_indication_song_change_animation_translation_y),
                mAmbientIndicationCollapsedContainer,
                newSong,
                newArtist);
    }

    public void performExpandAnimation() {
        if (mAnimationState != 0) {
            return;
        }
        mAnimationState = 1;
        Trace.beginAsyncSection("expand_animation", 2);
        mAmbientIndicationPlayContainer.setAlpha(0.0f);
        mAmbientIndicationLikeContainer.setAlpha(0.0f);
        mAmbientIndicationPlayIcon.setAlpha(0.0f);
        mAmbientIndicationLikeIcon.setAlpha(0.0f);
        updateIcons();
        mAmbientIndicationContainerBackground.setVisibility(View.VISIBLE);
        mIsCurrentlyInExpandedState = true;
        setContentDescriptionForOuterContainer();
        bindArtworkAndColors();
        mAmbientIndicationActionContainer.setVisibility(View.VISIBLE);
        mAmbientIndicationExtendedContainer.post(() -> {
            if (mIsCurrentlyInExpandedState) {
                animateCollapsedContainerTranslationX();
                animateActionContainerTranslationX();
            }
        });
    }

    public void performCollapseAnimation() {
        if (mAnimationState != 0) {
            return;
        }
        mAnimationState = 2;
        Trace.beginAsyncSection("collapse_animation", 4);
        mIsCurrentlyInExpandedState = false;
        setContentDescriptionForOuterContainer();
        boolean hadLoadedArt = mCurrentLoadedAlbumArtUri != null;
        mCurrentLoadedAlbumArtUri = null;
        updateColors();
        mAmbientIndicationExtendedContainer.post(() -> {
            if (mIsCurrentlyInExpandedState) {
                return;
            }
            animateCollapsedContainerTranslationX();
            animateActionContainerTranslationX();
            AmbientIndicationAnimationHelper.INSTANCE.animateActionButtonsAlphaWithSpring(
                    mAmbientIndicationLikeContainer,
                    mAmbientIndicationLikeIcon,
                    mAmbientIndicationActionContainer,
                    0.0f,
                    0.75f);
            AmbientIndicationAnimationHelper.INSTANCE.animateActionButtonsAlphaWithSpring(
                    mAmbientIndicationPlayContainer,
                    mAmbientIndicationPlayIcon,
                    mAmbientIndicationActionContainer,
                    0.0f,
                    0.75f);
            Drawable drawable = getContext().getDrawable(R.drawable.ic_now_playing_lockscreen);
            if (drawable != null) {
                drawable.mutate();
            }
            if (hadLoadedArt) {
                AmbientIndicationAnimationHelper.INSTANCE
                        .animateIconAndThumbnailOnCollapseWithAlbumArt(mIconView, drawable);
            } else {
                AmbientIndicationAnimationHelper.INSTANCE
                        .animateIconAndThumbnailOnCollapseNoAlbumArt(mIconView, drawable);
            }
            AmbientIndicationAnimationHelper.INSTANCE.animateBackgroundArtworkInCollapse(
                    mAmbientIndicationContainerBackground);
        });
    }

    public void restoreToCollapsedState() {
        if (mIsCurrentlyInExpandedState) {
            performCollapseAnimation();
            return;
        }
        mAmbientIndicationActionContainer.setVisibility(View.GONE);
        mAmbientIndicationExtendedContainer.setBackground(null);
        mIsCurrentlyInExpandedState = false;
        adjustTextContainerPadding();
        mCurrentLoadedAlbumArtUri = null;
    }

    public void animateCollapsedContainerTranslationX() {
        int startPadding;
        if (mAmbientIndicationTextContainer.getVisibility() == View.GONE) {
            startPadding = 0;
        } else {
            startPadding =
                    getResources()
                                    .getDimensionPixelSize(
                                            R.dimen
                                                    .ambient_indication_extended_text_container_start_padding_collapsed)
                            + (mAmbientIndicationTextContainer.getWidth()
                                    - mAmbientIndicationTextContainer.getPaddingStart());
        }
        float translationX =
                ((mAmbientIndicationExtendedContainer.getWidth()
                                        - mAmbientIndicationExtendedContainer.getPaddingStart()
                                        - mAmbientIndicationExtendedContainer.getPaddingEnd())
                                - (mIconView.getWidth() + startPadding))
                        / 2.0f;
        AtomicInteger animationEndCounter = new AtomicInteger(0);
        int gravity = mIsCurrentlyInExpandedState ? Gravity.START : Gravity.CENTER;
        AtomicBoolean hasTriggeredActionContainerAlphaAnim = new AtomicBoolean(false);
        DynamicAnimation.OnAnimationUpdateListener updateListener =
                new DynamicAnimation.OnAnimationUpdateListener() {
                    @Override
                    public void onAnimationUpdate(
                            DynamicAnimation animation, float value, float velocity) {
                        if (!hasTriggeredActionContainerAlphaAnim.get()
                                && Math.abs(value) / translationX >= 0.37f) {
                            AmbientIndicationAnimationHelper.INSTANCE
                                    .animateActionButtonsAlphaWithSpring(
                                            mAmbientIndicationLikeContainer,
                                            mAmbientIndicationLikeIcon,
                                            mAmbientIndicationActionContainer,
                                            1.0f,
                                            0.6f);
                            AmbientIndicationAnimationHelper.INSTANCE
                                    .animateActionButtonsAlphaWithSpring(
                                            mAmbientIndicationPlayContainer,
                                            mAmbientIndicationPlayIcon,
                                            mAmbientIndicationActionContainer,
                                            1.0f,
                                            0.6f);
                            hasTriggeredActionContainerAlphaAnim.set(true);
                        }
                    }
                };
        Runnable onEnd =
                () -> {
                    if (animationEndCounter.incrementAndGet() == 2) {
                        mIconView.setTranslationX(0.0f);
                        mAmbientIndicationTextContainer.setTranslationX(0.0f);
                        mAmbientIndicationCollapsedContainer.setGravity(
                                gravity | Gravity.CENTER_VERTICAL);
                        adjustTextContainerPadding();
                    }
                };
        float textTranslationX = translationX - getPixelsFromDp(14);
        float direction = mIsCurrentlyInExpandedState ? -1 : 1;
        SpringForce springForce = AmbientIndicationAnimationUtils.defaultSpatialSpec;
        AmbientIndicationAnimationUtils.animateTranslationX(
                mIconView,
                translationX * direction,
                mIsCurrentlyInExpandedState ? updateListener : null,
                onEnd,
                springForce);
        AmbientIndicationAnimationUtils.animateTranslationX(
                mAmbientIndicationTextContainer,
                direction * textTranslationX,
                null,
                onEnd,
                springForce);
    }

    public void animateActionContainerTranslationX() {
        float translationX =
                ((mAmbientIndicationExtendedContainer.getWidth()
                                        - mAmbientIndicationExtendedContainer.getPaddingStart()
                                        - mAmbientIndicationExtendedContainer.getPaddingEnd())
                                - mAmbientIndicationActionContainer.getWidth())
                        / 2.0f;
        boolean expanded = mIsCurrentlyInExpandedState;
        int gravity = expanded ? Gravity.END : Gravity.CENTER;
        AmbientIndicationAnimationUtils.animateTranslationX(
                mAmbientIndicationActionContainer,
                (expanded ? 1 : -1) * translationX,
                null,
                () -> finishActionContainerTranslation(gravity),
                AmbientIndicationAnimationUtils.defaultSpatialSpec);
    }

    private void finishActionContainerTranslation(int gravity) {
        mAmbientIndicationActionContainer.setTranslationX(0.0f);
        FrameLayout.LayoutParams layoutParams =
                (FrameLayout.LayoutParams) mAmbientIndicationActionContainer.getLayoutParams();
        layoutParams.gravity = gravity | Gravity.CENTER_VERTICAL;
        mAmbientIndicationActionContainer.setLayoutParams(layoutParams);
        if (mIsCurrentlyInExpandedState) {
            Trace.endAsyncSection("expand_animation", 2);
        } else {
            Trace.endAsyncSection("collapse_animation", 4);
        }
        mAnimationState = 0;
    }

    public void setContentDescriptionForOuterContainer() {
        View focusTarget = null;
        CharSequence description = null;
        if (mUsingExtendedIndication && mExtendedIndication != null) {
            if (mExtendedIndication.isRecognitionResult) {
                focusTarget =
                        mIsCurrentlyInExpandedState
                                ? mAmbientIndicationExtendedContainer
                                : mAmbientIndicationCollapsedContainer;
                description =
                        getContext()
                                .getString(
                                        R.string
                                                .accessibility_now_playing_container_recognition_result_content_description,
                                        mExtendedIndication.songTitle,
                                        mExtendedIndication.artistName);
            } else {
                focusTarget = mTextView;
                description =
                        mExtendedIndication.isSongSearching
                                ? getContext()
                                        .getString(
                                                R.string
                                                        .accessibility_now_playing_container_song_searching_content_description)
                                : mAmbientMusicText;
            }
        }
        updateContainerAccessibility(
                mAmbientIndicationCollapsedContainer,
                focusTarget == mAmbientIndicationCollapsedContainer,
                description);
        updateContainerAccessibility(
                mAmbientIndicationExtendedContainer,
                focusTarget == mAmbientIndicationExtendedContainer,
                description);
        updateContainerAccessibility(mTextView, focusTarget == mTextView, description);
    }

    public void adjustTextContainerPadding() {
        int startPadding =
                getResources()
                        .getDimensionPixelSize(
                                mIsCurrentlyInExpandedState
                                        ? R.dimen
                                                .ambient_indication_extended_text_container_start_padding_expanded
                                        : R.dimen
                                                .ambient_indication_extended_text_container_start_padding_collapsed);
        int endPadding =
                mUsingExtendedIndication && !TextUtils.isEmpty(mAmbientMusicText)
                        ? getResources()
                                .getDimensionPixelSize(
                                        R.dimen
                                                .ambient_indication_extended_text_container_end_padding)
                        : 0;
        if (!mUsingExtendedIndication) {
            startPadding = 0;
        }
        mAmbientIndicationTextContainer.setPaddingRelative(
                startPadding,
                mAmbientIndicationTextContainer.getPaddingTop(),
                endPadding,
                mAmbientIndicationTextContainer.getPaddingBottom());
    }

    public void updateColors() {
        if (mTextColorAnimator != null && mTextColorAnimator.isRunning()) {
            mTextColorAnimator.cancel();
        }
        int defaultColor = mTextView.getTextColors().getDefaultColor();
        int targetColor = mDozing ? Color.WHITE : mTextColor;
        if (defaultColor == targetColor) {
            mTextView.setTextColor(targetColor);
            if (mUsingExtendedIndication) {
                mTextViewExtended.setTextColor(targetColor);
            }
            if (mIsCurrentlyInExpandedState) {
                return;
            }
            mIconView.setImageTintList(ColorStateList.valueOf(targetColor));
            return;
        }
        mTextColorAnimator = ValueAnimator.ofArgb(defaultColor, targetColor);
        mTextColorAnimator.setInterpolator(Interpolators.LINEAR_OUT_SLOW_IN);
        mTextColorAnimator.setDuration(500L);
        mTextColorAnimator.addUpdateListener(animation -> {
            int color = (Integer) animation.getAnimatedValue();
            mTextView.setTextColor(color);
            if (mUsingExtendedIndication) {
                mTextViewExtended.setTextColor(color);
            }
            if (!mIsCurrentlyInExpandedState) {
                mIconView.setImageTintList(ColorStateList.valueOf(color));
            }
        });
        mTextColorAnimator.addListener(
                new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        mTextColorAnimator = null;
                    }
                });
        mTextColorAnimator.start();
    }

    public void updateContainerWidthOnFoldableDevice(int screenWidthDp, int smallestScreenWidthDp) {
        if (!mEnabledExtendedInteraction) {
            return;
        }
        int widthPx =
                smallestScreenWidthDp >= 600
                        ? getPixelsFromDp((screenWidthDp / 2) - 24)
                        : getPixelsFromDp(screenWidthDp);
        if (mAmbientIndicationInfoContainer == null) {
            mAmbientIndicationInfoContainer = findViewById(R.id.ambient_indication_info_container);
        }
        ConstraintLayout.LayoutParams layoutParams =
                (ConstraintLayout.LayoutParams) mAmbientIndicationInfoContainer.getLayoutParams();
        if (widthPx != layoutParams.width) {
            layoutParams.width = widthPx;
            mAmbientIndicationInfoContainer.setLayoutParams(layoutParams);
            if (mEnabledExtendedInteraction) {
                mAmbientIndicationExtendedContainer.post(this::updateTextEllipsizing);
            }
        }
    }

    public void updateIcons() {
        ExpandedIndicationData expandedIndicationData = mExtendedIndication.expandedIndicationData;
        mAmbientIndicationLikeContainer.setVisibility(View.VISIBLE);
        String dmpPackageName = expandedIndicationData.dmpPackageName;
        mAmbientIndicationLikeIcon.setImageResource(
                expandedIndicationData.isFavorite
                        ? R.drawable.ic_now_playing_heart_minus
                        : R.drawable.ic_now_playing_heart_plus);
        mAmbientIndicationLikeIcon.setContentDescription(
                expandedIndicationData.isFavorite
                        ? getContext().getString(R.string.accessibility_now_playing_like_icon)
                        : getContext().getString(R.string.accessibility_now_playing_unlike_icon));
        if (expandedIndicationData.dmpIntent == null) {
            mAmbientIndicationPlayContainer.setVisibility(View.GONE);
            return;
        }
        if (TextUtils.isEmpty(dmpPackageName)) {
            // No single target app (e.g. the system chooser), so use a generic icon.
            mAmbientIndicationPlayIcon.setImageResource(R.drawable.ic_now_playing_play);
            mAmbientIndicationPlayContainer.setVisibility(View.VISIBLE);
            return;
        }
        Drawable applicationIcon = mMusicAppIconCache.get(dmpPackageName);
        if (applicationIcon == null) {
            try {
                applicationIcon =
                        getContext().getPackageManager().getApplicationIcon(dmpPackageName);
                if (applicationIcon instanceof AdaptiveIconDrawable) {
                    AdaptiveIconDrawable adaptiveIcon = (AdaptiveIconDrawable) applicationIcon;
                    Drawable monochrome = adaptiveIcon.getMonochrome();
                    if (monochrome == null) {
                        monochrome = adaptiveIcon.getForeground();
                    }
                    int sizePx = getPixelsFromDp(36);
                    monochrome.setBounds(0, 0, sizePx, sizePx);
                    applicationIcon = monochrome;
                }
            } catch (PackageManager.NameNotFoundException e) {
                Log.w(
                        TAG,
                        "Failed to get icon for music app with package name: " + dmpPackageName,
                        e);
                applicationIcon = null;
            }
            if (applicationIcon != null) {
                mMusicAppIconCache.put(dmpPackageName, applicationIcon);
            }
        }
        mAmbientIndicationPlayIcon.setImageDrawable(applicationIcon);
        mAmbientIndicationPlayContainer.setVisibility(View.VISIBLE);
    }

    private void bindArtworkAndColors() {
        Trace.beginAsyncSection("bind_artwork", 3);
        mAmbientIndicationExtendedContainer.post(() -> {
            if (!mIsCurrentlyInExpandedState
                    || mExtendedIndication == null
                    || mExtendedIndication.expandedIndicationData == null) {
                return;
            }
            int width = mAmbientIndicationExtendedContainer.getWidth();
            int height = mAmbientIndicationExtendedContainer.getHeight();
            Uri uri = mExtendedIndication.expandedIndicationData.albumArtUri;
            Function4<LayerDrawable, ColorScheme, Uri, Drawable, Unit> callback =
                    new Function4<>() {
                        @Override
                        public Unit invoke(
                                LayerDrawable artwork,
                                ColorScheme colorScheme,
                                Uri albumArtUri,
                                Drawable smallIcon) {
                            updateColorScheme(artwork, colorScheme, albumArtUri, smallIcon);
                            return Unit.INSTANCE;
                        }
                    };

            AmbientIndicationArtworkHelper.ArtworkResult cached =
                    AmbientIndicationArtworkHelper.lastArtworkResult;
            if (cached != null && Objects.equals(uri, cached.albumArtUri)) {
                updateColorScheme(
                        cached.artwork, cached.colorScheme, cached.albumArtUri, cached.smallIcon);
                return;
            }
            AmbientIndicationArtworkHelper.INSTANCE.processArtwork(
                    getContext(),
                    mImageLoader,
                    uri,
                    width,
                    height,
                    mHandler,
                    mBackgroundExecutor,
                    callback);
        });
    }

    public void updateColorScheme(
            Drawable artwork, ColorScheme colorScheme, Uri albumArtUri, Drawable smallIcon) {
        AmbientIndicationAnimationHelper.INSTANCE.animateBackgroundArtworkInExpand(
                getContext(),
                mMainDelayableExecutor,
                mAmbientIndicationContainerBackground,
                artwork,
                colorScheme);
        if (smallIcon == null) {
            AmbientIndicationAnimationHelper.INSTANCE.animateIconAndThumbnailOnExpandNoAlbumArt(
                    getContext(), mIconView);
        } else {
            AmbientIndicationAnimationHelper.INSTANCE.animateIconAndThumbnailOnExpandWithAlbumArt(
                    mIconView, smallIcon);
        }
        AmbientIndicationAnimationHelper.INSTANCE.updateActionContainerColors(
                getContext(),
                Arrays.asList(mAmbientIndicationPlayContainer, mAmbientIndicationLikeContainer),
                Arrays.asList(mAmbientIndicationPlayIcon, mAmbientIndicationLikeIcon),
                colorScheme);
        AmbientIndicationAnimationHelper.INSTANCE.animateTextColors(
                getContext(),
                Arrays.asList(mTextView, mTextViewExtended),
                artwork != null,
                mTextColor);

        mCurrentLoadedAlbumArtUri = albumArtUri;
    }

    protected WakeLock createWakeLock() {
        return mDelayedWakeLockFactory.create("AmbientIndication");
    }

    public Drawable getAmbientMusicNoteIcon() {
        if (mAmbientMusicNoteIcon == null) {
            Drawable drawable =
                    mUsingExtendedIndication
                            ? getContext().getDrawable(R.drawable.ic_now_playing_lockscreen)
                            : getContext()
                                    .getDrawable(com.android.systemui.res.R.drawable.ic_music_note);
            mAmbientMusicNoteIcon = drawable;
            if (drawable != null) {
                drawable.mutate();
            }
        }
        return mAmbientMusicNoteIcon;
    }

    public int getPixelsFromDp(int dp) {
        return (int)
                TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_DIP, dp, getResources().getDisplayMetrics());
    }

    public boolean isExtendedIndicationRecognitionResult() {
        return mUsingExtendedIndication
                && mExtendedIndication != null
                && mExtendedIndication.isRecognitionResult;
    }

    public boolean isExtendedIndicationToBeExpanded() {
        return mUsingExtendedIndication
                && mExtendedIndication != null
                && mExtendedIndication.expandedIndicationData != null;
    }
}
