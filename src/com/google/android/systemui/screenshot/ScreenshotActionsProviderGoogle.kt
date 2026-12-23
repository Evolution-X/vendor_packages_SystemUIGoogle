/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.google.android.systemui.screenshot

import android.app.Notification
import android.app.assist.AssistContent
import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.os.Process
import android.os.UserHandle
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.log.DebugLogger.debugLog
import com.android.systemui.res.R as AR
import com.android.systemui.screencapture.record.domain.interactor.ScreenCaptureRecordFeaturesInteractor
import com.android.systemui.screenshot.ActionExecutor
import com.android.systemui.screenshot.ActionIntentCreator
import com.android.systemui.screenshot.DefaultScreenshotActions
import com.android.systemui.screenshot.LensScreenshotReceiver
import com.android.systemui.screenshot.LogConfig
import com.android.systemui.screenshot.ScreenshotActionsController
import com.android.systemui.screenshot.ScreenshotActionsController.Companion.BUTTON_UNINITIALIZED
import com.android.systemui.screenshot.ScreenshotActionsProvider
import com.android.systemui.screenshot.ScreenshotData
import com.android.systemui.screenshot.ScreenshotEvent.SCREENSHOT_PREVIEW_TAPPED
import com.android.systemui.screenshot.ScreenshotEvent.SCREENSHOT_SMART_ACTION_TAPPED
import com.android.systemui.screenshot.ScreenshotLogger
import com.android.systemui.screenshot.ScreenshotSavedResult
import com.android.systemui.screenshot.ScrollClickCallback
import com.android.systemui.screenshot.ThumbnailObserver
import com.android.systemui.screenshot.ui.viewmodel.ActionButton
import com.android.systemui.screenshot.ui.viewmodel.ActionButtonAppearance
import com.android.systemui.screenshot.ui.viewmodel.PreviewAction
import com.google.android.apps.pixel.pearl.suggestion.PearlAction
import com.google.android.apps.pixel.pearl.suggestion.PearlActionClient.AvailabilityStatus
import com.google.android.apps.pixel.pearl.suggestion.PearlActionClientImpl
import com.google.android.systemui.res.R
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Screenshot actions with Pearl (save for later and suggested actions), the Remember chip and the
 * quick share and smart actions from the screenshot smart actions provider, on top of AOSP's
 * default actions.
 */
class ScreenshotActionsProviderGoogle
@AssistedInject
constructor(
    private val context: Context,
    private val smartActionsProvider: SmartActionsProvider,
    private val screenshotLogger: ScreenshotLogger,
    thumbnailObserver: ThumbnailObserver,
    defaultActionsFactory: DefaultScreenshotActions.Factory,
    private val rememberController: RememberController,
    @Background private val bgDispatcher: CoroutineDispatcher,
    @Main private val mainDispatcher: CoroutineDispatcher,
    @Application private val applicationScope: CoroutineScope,
    private val actionIntentCreator: ActionIntentCreator,
    screenCaptureRecordFeaturesInteractor: ScreenCaptureRecordFeaturesInteractor,
    @Assisted val requestId: UUID,
    @Assisted val request: ScreenshotData,
    @Assisted val actionExecutor: ActionExecutor,
    @Assisted val actionsCallback: ScreenshotActionsController.ActionsCallback,
) : ScreenshotActionsProvider {
    // Stock injects an assisted factory for the client (after screenshotLogger) that passes the
    // same root Context. PearlLib has a plain constructor, so it's built here.
    private val actionClient = PearlActionClientImpl(context, request.userHandle)
    private val isCurrentProfile = request.userHandle == Process.myUserHandle()
    private val pearlEnabled =
        actionClient.getAvailabilityStatus() != AvailabilityStatus.UNAVAILABLE
    // Stock no longer adds the Pearl reminder chip, so this stays unset.
    private var reminderButtonId = BUTTON_UNINITIALIZED
    private var scrollButtonId = BUTTON_UNINITIALIZED
    private var rememberButtonId = BUTTON_UNINITIALIZED
    private val requestIdString = String.format("Screenshot_%s", requestId)
    private val defaultActions = defaultActionsFactory.create(actionExecutor, request, ::defer)
    private val scrollAppearance =
        defaultActions.resolveIds(
            AR.drawable.ic_screenshot_scroll,
            null,
            AR.string.screenshot_scroll_label,
        )

    private val saveToStorageAppearance =
        defaultActions.resolveIds(
            AR.drawable.ic_screenshot_save,
            null,
            AR.string.screenshot_save_to_storage_label,
        )
    private val isClipboardOnly: Boolean
        get() =
            Settings.System.getIntForUser(
                context.contentResolver,
                Settings.System.SCREENSHOT_CLIPBOARD_ONLY,
                0,
                UserHandle.USER_CURRENT,
            ) == 1

    /** Pearl's ID for the saved screenshot: 0 until Pearl answers, -1 if it failed. */
    private var containerId = 0L
    private var onScrollClick: ScrollClickCallback? = null
    private var pendingAction: (suspend (ScreenshotSavedResult) -> Unit)? = null
    private var result: ScreenshotSavedResult? = null
    /** Whether a chip came after the Remember chip, which then drops its label. */
    private var actionAddedAfterRemember = false

    init {
        (thumbnailObserver as? ThumbnailObserverGoogle)?.pearlEnabled = pearlEnabled
        if (pearlEnabled) {
            applicationScope.launch { actionClient.connect() }
        }

        actionsCallback.providePreviewAction(
            if (pearlEnabled) {
                PreviewAction(context.resources.getString(R.string.screenshot_view_description)) {
                    onPearlPreview()
                }
            } else {
                defaultActions.previewAction()
            }
        )
        provideActionButton(defaultActions.shareButton())
        if (screenCaptureRecordFeaturesInteractor.isLargeScreen) {
            provideActionButton(defaultActions.copyButton())
            if (defaultActions.hasImageViewer()) {
                provideActionButton(defaultActions.openButton())
            }
        } else if (!isClipboardOnly) {
            provideActionButton(defaultActions.editButton())
        }
        if (isClipboardOnly) {
            provideActionButton(
                ActionButton(saveToStorageAppearance) {
                    debugLog(LogConfig.DEBUG_ACTIONS) { "Save to storage tapped" }
                    actionsCallback.saveToStorage()
                }
            )
        }
        if (LensScreenshotReceiver.isGSAEnabled(context)) {
            provideActionButton(defaultActions.lensButton())
        }
        fetchRememberButton()

        if (isCurrentProfile) {
            smartActionsProvider.requestQuickShare(request, requestIdString) { quickShare ->
                if (quickShare.actionIntent.isImmutable) {
                    Log.w(TAG, "Received immutable quick share pending intent; ignoring")
                } else {
                    provideActionButton(
                        ActionButton(
                            ActionButtonAppearance(
                                quickShare.getIcon().loadDrawable(context),
                                quickShare.title,
                                quickShare.title,
                                tint = false,
                            )
                        ) {
                            onQuickShare(quickShare)
                        }
                    )
                }
            }
        }

        if (screenCaptureRecordFeaturesInteractor.isLargeScreen) {
            provideActionButton(defaultActions.deleteButton(applicationScope))
        }
    }

    override fun onScrollChipReady(onClick: ScrollClickCallback) {
        onScrollClick = onClick
        if (scrollButtonId == BUTTON_UNINITIALIZED) {
            scrollButtonId =
                provideActionButton(
                    ActionButton(scrollAppearance) {
                        defer { result -> onScrollClick?.invoke(result.uri) }
                    }
                )
        }
    }

    override fun onScrollChipInvalidated(remove: Boolean) {
        onScrollClick = null
        if (remove && scrollButtonId != BUTTON_UNINITIALIZED) {
            actionsCallback.updateActionButtonVisibility(scrollButtonId, false)
        }
    }

    override fun setCompletedScreenshot(result: ScreenshotSavedResult) {
        // Saving a clipboard only screenshot to storage completes it a second time.
        val isReplacement = this.result != null
        this.result = result
        if (pearlEnabled) {
            mayContainerAndScreenshotUriReady()
        }
        pendingAction?.also { applicationScope.launch { it.invoke(result) } }
        pendingAction = null
        if (isCurrentProfile && !isReplacement) {
            smartActionsProvider.requestSmartActions(request, requestIdString, result) { actions ->
                actions.forEach { action ->
                    provideActionButton(
                        ActionButton(
                            ActionButtonAppearance(
                                action.getIcon().loadDrawable(context),
                                action.title,
                                action.title,
                                tint = false,
                            )
                        ) {
                            screenshotLogger.log(SCREENSHOT_SMART_ACTION_TAPPED, request)
                            actionExecutor.sendPendingIntent(action.actionIntent)
                        }
                    )
                }
            }
        }
    }

    override fun onAssistContent(assistContent: AssistContent?) {
        defaultActions.webUri = assistContent?.webUri
        if (pearlEnabled) {
            // ??? R8 dropped the message (DEBUG_ACTIONS is false).
            debugLog(LogConfig.DEBUG_ACTIONS) { "Sending screenshot to Pearl" }
            applicationScope.launch {
                actionClient.saveScreenshotAndProvideActions(
                    requireNotNull(request.bitmap),
                    request.topComponent,
                    assistContent,
                    request.source,
                    request.taskId,
                    onSaved = { containerId ->
                        this@ScreenshotActionsProviderGoogle.containerId = containerId
                        if (containerId != -1L) {
                            mayContainerAndScreenshotUriReady()
                            if (!actionAddedAfterRemember) {
                                updateRememberButtonLabel(containerId)
                            }
                        } else if (reminderButtonId != BUTTON_UNINITIALIZED) {
                            actionsCallback.updateActionButtonVisibility(reminderButtonId, false)
                        }
                    },
                    onNewActions = { actions ->
                        actions.forEach { action ->
                            provideActionButton(action.toActionButton(context, actionExecutor))
                        }
                    },
                )
            }
        }
    }

    private fun fetchRememberButton() {
        applicationScope.launch(bgDispatcher) {
            if (rememberController.isRememberEnabled(request.userHandle)) {
                withContext(mainDispatcher) {
                    screenshotLogger.log(ScreenshotEventGoogle.SCREENSHOT_REMEMBER_SHOWN, request)
                    rememberButtonId =
                        actionsCallback.provideActionButton(
                            ActionButton(rememberController.getRememberButtonAppearance()) {
                                screenshotLogger.log(
                                    ScreenshotEventGoogle.SCREENSHOT_REMEMBER_TAPPED,
                                    request,
                                )
                                defer { result ->
                                    val success =
                                        withContext(bgDispatcher) {
                                            rememberController.executeRemember(result.uri)
                                        }
                                    withContext(mainDispatcher) {
                                        if (success) {
                                            actionExecutor.viewProxy.requestDismissal(null)
                                        } else {
                                            Toast.makeText(
                                                    context,
                                                    R.string.screenshot_remember_failed,
                                                    Toast.LENGTH_SHORT,
                                                )
                                                .show()
                                        }
                                    }
                                }
                            }
                        )
                }
            }
        }
    }

    private fun updateRememberButtonLabel(containerId: Long) {
        applicationScope.launch(bgDispatcher) {
            val label = actionClient.getRememberButtonLabel(containerId) ?: return@launch
            withContext(mainDispatcher) {
                screenshotLogger.log(
                    ScreenshotEventGoogle.SCREENSHOT_REMEMBER_LABEL_UPDATED,
                    request,
                )
                if (rememberButtonId != BUTTON_UNINITIALIZED && !actionAddedAfterRemember) {
                    actionsCallback.updateActionButtonLabel(rememberButtonId, label)
                }
            }
        }
    }

    private fun onPearlPreview() {
        debugLog(LogConfig.DEBUG_ACTIONS) { "Preview tapped" }
        screenshotLogger.log(SCREENSHOT_PREVIEW_TAPPED, request)
        defer { result ->
            val id = containerId
            if (id != 0L) {
                actionExecutor.startSharedTransition(
                    if (id == -1L) {
                        actionIntentCreator.createEdit(result.uri)
                    } else {
                        actionClient.createScreenshotPreviewIntent(result.uri, id)
                    },
                    result.user,
                )
            }
        }
    }

    private fun onQuickShare(quickShare: Notification.Action) {
        // ??? R8 dropped the message (DEBUG_ACTIONS is false).
        debugLog(LogConfig.DEBUG_ACTIONS) { "Quick share tapped" }
        defer { result ->
            screenshotLogger.log(SCREENSHOT_SMART_ACTION_TAPPED, request)
            actionExecutor.sendPendingIntent(
                smartActionsProvider.wrapIntent(
                    quickShare,
                    result.uri,
                    result.subject,
                    requestIdString,
                )
            )
        }
    }

    private fun provideActionButton(actionButton: ActionButton): Int {
        if (rememberButtonId != BUTTON_UNINITIALIZED) {
            actionAddedAfterRemember = true
            actionsCallback.updateActionButtonLabel(rememberButtonId, "")
        }
        return actionsCallback.provideActionButton(actionButton)
    }

    /** Hands the saved screenshot's URI to Pearl once both it and the container ID are known. */
    private fun mayContainerAndScreenshotUriReady() {
        val result = result ?: return
        // Stock only skips the unset ID here, so a failed (-1) container still gets the URI.
        if (containerId != 0L) {
            actionClient.onScreenshotUriReady(containerId, result.uri)
        }
    }

    private fun defer(onResult: suspend (ScreenshotSavedResult) -> Unit) {
        result?.let { applicationScope.launch { onResult.invoke(it) } }
            ?: run { pendingAction = onResult }
    }

    @AssistedFactory
    interface Factory : ScreenshotActionsProvider.Factory {
        override fun create(
            requestId: UUID,
            request: ScreenshotData,
            actionExecutor: ActionExecutor,
            actionsCallback: ScreenshotActionsController.ActionsCallback,
        ): ScreenshotActionsProviderGoogle
    }

    private companion object {
        const val TAG = "ScreenshotActionsPrvdr"
    }
}

// ??? Stock has this as a top-level function in this file; R8 inlined it and its name is lost.
private fun PearlAction.toActionButton(context: Context, actionExecutor: ActionExecutor) =
    ActionButton(
        ActionButtonAppearance(BitmapDrawable(context.resources, icon), label, description, tint)
    ) {
        actionExecutor.sendPendingIntent(action)
    }
