package com.google.android.systemui.keyguard.ui.sections

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import androidx.constraintlayout.widget.Barrier
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintSet
import com.android.keyguard.KeyguardUpdateMonitor
import com.android.systemui.common.ui.domain.interactor.ConfigurationInteractor
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.graphics.ImageLoader
import com.android.systemui.keyguard.domain.interactor.KeyguardInteractor
import com.android.systemui.keyguard.shared.model.KeyguardSection
import com.android.systemui.keyguard.ui.viewmodel.KeyguardRootViewModel
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.plugins.FalsingManager
import com.android.systemui.power.domain.interactor.PowerInteractor
import com.android.systemui.res.R as AR
import com.android.systemui.util.concurrency.DelayableExecutor
import com.android.systemui.util.wakelock.DelayedWakeLock
import com.google.android.systemui.keyguard.ui.binder.KeyguardAmbientIndicationAreaViewBinder
import com.google.android.systemui.keyguard.ui.viewmodel.KeyguardAmbientIndicationViewModel
import com.google.android.systemui.res.R
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlinx.coroutines.DisposableHandle

@SysUISingleton
class DefaultAmbientIndicationAreaSection
@Inject
constructor(
    @Application private val context: Context,
    private val keyguardAmbientIndicationViewModel: KeyguardAmbientIndicationViewModel,
    private val powerInteractor: PowerInteractor,
    private val keyguardUpdateMonitor: KeyguardUpdateMonitor,
    private val activityStarter: ActivityStarter,
    private val delayedWakeLockFactory: DelayedWakeLock.Factory,
    private val keyguardInteractor: KeyguardInteractor,
    private val configurationInteractor: ConfigurationInteractor,
    private val imageLoader: ImageLoader,
    private val keyguardRootViewModel: KeyguardRootViewModel,
    private val falsingManager: FalsingManager,
    @Main private val mainDelayableExecutor: DelayableExecutor,
    @Background private val backgroundExecutor: Executor,
) : KeyguardSection() {

    private var ambientIndicationAreaHandle: DisposableHandle? = null

    private val isPixel =
        "google".equals(android.os.Build.BRAND, ignoreCase = true) ||
            "google".equals(android.os.Build.MANUFACTURER, ignoreCase = true)

    override fun addViews(constraintLayout: ConstraintLayout) {
        val view =
            LayoutInflater.from(constraintLayout.context)
                .inflate(R.layout.ambient_indication, constraintLayout, false)
        constraintLayout.addView(view)
        constraintLayout.addView(
            Barrier(constraintLayout.context).apply {
                id = R.id.ambient_indication_top_barrier
                setAllowsGoneWidget(false)
            }
        )
    }

    override fun applyConstraints(constraintSet: ConstraintSet) {
        constraintSet.constrainWidth(
            R.id.ambient_indication_container,
            ConstraintLayout.LayoutParams.MATCH_PARENT,
        )
        // Only Pixels keep the stock placement under the sensor. On other UDFPS devices the band
        // under it is too small (low sensors) or holds the dynamic bar card, which Now Playing
        // would cover, so the container sits above the icon exactly like on non-UDFPS devices.
        val belowSensor = isPixel && keyguardUpdateMonitor.isUdfpsSupported()
        if (belowSensor) {
            constraintSet.constrainHeight(R.id.ambient_indication_container, 0)
            // The layout's bottom margin is for sitting above the icon. Under the sensor it would
            // eat into the band and can collapse the container, cutting off lyrics/Now Playing.
            constraintSet.setMargin(R.id.ambient_indication_container, ConstraintSet.BOTTOM, 0)
            // Never collapse below the pill height; if the band is smaller, grow downward from
            // the sensor instead of being squeezed.
            constraintSet.constrainMinHeight(
                R.id.ambient_indication_container,
                context.resources.getDimensionPixelSize(R.dimen.ambient_indication_udfps_min_height),
            )
            constraintSet.setVerticalBias(R.id.ambient_indication_container, 0f)
            constraintSet.connect(
                R.id.ambient_indication_container,
                ConstraintSet.TOP,
                AR.id.device_entry_icon_view,
                ConstraintSet.BOTTOM,
            )
            constraintSet.connect(
                R.id.ambient_indication_container,
                ConstraintSet.BOTTOM,
                AR.id.keyguard_indication_area,
                ConstraintSet.TOP,
            )
            constraintSet.connect(
                R.id.ambient_indication_container,
                ConstraintSet.START,
                ConstraintSet.PARENT_ID,
                ConstraintSet.START,
            )
            constraintSet.connect(
                R.id.ambient_indication_container,
                ConstraintSet.END,
                ConstraintSet.PARENT_ID,
                ConstraintSet.END,
            )
        } else {
            // Charging and other indications can sit above a low fingerprint sensor. Reserve
            // whichever view starts higher so the ambient icon/text never shares their row.
            constraintSet.createBarrier(
                R.id.ambient_indication_top_barrier,
                Barrier.TOP,
                0,
                *intArrayOf(AR.id.device_entry_icon_view, AR.id.keyguard_indication_area),
            )
            constraintSet.getConstraint(R.id.ambient_indication_top_barrier)
                .layout.mBarrierAllowsGoneWidgets = false
            constraintSet.clear(R.id.ambient_indication_container, ConstraintSet.TOP)
            constraintSet.constrainMinHeight(R.id.ambient_indication_container, 0)
            constraintSet.constrainHeight(
                R.id.ambient_indication_container,
                ConstraintSet.WRAP_CONTENT,
            )
            constraintSet.connect(
                R.id.ambient_indication_container,
                ConstraintSet.BOTTOM,
                R.id.ambient_indication_top_barrier,
                ConstraintSet.TOP,
                context.resources.getDimensionPixelSize(R.dimen.ambient_indication_row_spacing),
            )
            constraintSet.connect(
                R.id.ambient_indication_container,
                ConstraintSet.START,
                ConstraintSet.PARENT_ID,
                ConstraintSet.START,
            )
            constraintSet.connect(
                R.id.ambient_indication_container,
                ConstraintSet.END,
                ConstraintSet.PARENT_ID,
                ConstraintSet.END,
            )
        }
    }

    override fun bindData(constraintLayout: ConstraintLayout) {
        ambientIndicationAreaHandle =
            KeyguardAmbientIndicationAreaViewBinder.bind(
                viewGroup = constraintLayout,
                viewModel = keyguardAmbientIndicationViewModel,
                powerInteractor = powerInteractor,
                keyguardUpdateMonitor = keyguardUpdateMonitor,
                activityStarter = activityStarter,
                delayedWakeLockFactory = delayedWakeLockFactory,
                keyguardInteractor = keyguardInteractor,
                configurationInteractor = configurationInteractor,
                imageLoader = imageLoader,
                keyguardRootViewModel = keyguardRootViewModel,
                falsingManager = falsingManager,
                mainDelayableExecutor = mainDelayableExecutor,
                backgroundExecutor = backgroundExecutor,
            )
    }

    override fun removeViews(constraintLayout: ConstraintLayout) {
        ambientIndicationAreaHandle?.dispose()
        ambientIndicationAreaHandle = null
        val view = constraintLayout.findViewById<View>(R.id.ambient_indication_container)
        if (view != null) {
            constraintLayout.removeView(view)
        }
        constraintLayout.findViewById<View>(R.id.ambient_indication_top_barrier)?.let {
            constraintLayout.removeView(it)
        }
    }
}
