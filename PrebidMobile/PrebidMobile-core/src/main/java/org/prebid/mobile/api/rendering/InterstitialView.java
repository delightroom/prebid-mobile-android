/*
 *    Copyright 2018-2021 Prebid.org, Inc.
 *
 *    Licensed under the Apache License, Version 2.0 (the "License");
 *    you may not use this file except in compliance with the License.
 *    You may obtain a copy of the License at
 *
 *        http://www.apache.org/licenses/LICENSE-2.0
 *
 *    Unless required by applicable law or agreed to in writing, software
 *    distributed under the License is distributed on an "AS IS" BASIS,
 *    WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *    See the License for the specific language governing permissions and
 *    limitations under the License.
 */

package org.prebid.mobile.api.rendering;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.util.Log;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import org.prebid.mobile.AdSize;
import org.prebid.mobile.LogUtil;
import org.prebid.mobile.api.data.AdFormat;
import org.prebid.mobile.api.exceptions.AdException;
import org.prebid.mobile.configuration.AdUnitConfiguration;
import org.prebid.mobile.core.R;
import org.prebid.mobile.daro.DaroPrebidDialogListener;
import org.prebid.mobile.rendering.bidding.data.bid.BidResponse;
import org.prebid.mobile.rendering.bidding.interfaces.InterstitialViewListener;
import org.prebid.mobile.rendering.interstitial.DialogEventListener;
import org.prebid.mobile.rendering.models.AdDetails;
import org.prebid.mobile.rendering.models.CreativeModel;
import org.prebid.mobile.rendering.models.CreativeModelsMaker;
import org.prebid.mobile.rendering.models.internal.InternalFriendlyObstruction;
import org.prebid.mobile.rendering.networking.tracking.TrackingManager;
import org.prebid.mobile.rendering.session.manager.OmAdSessionManager;
import org.prebid.mobile.rendering.utils.constants.IntentActions;
import org.prebid.mobile.rendering.utils.helpers.InsetsUtils;
import org.prebid.mobile.rendering.video.OmEventTracker;
import org.prebid.mobile.rendering.video.VideoAdEvent;
import org.prebid.mobile.rendering.views.AdViewManager;
import org.prebid.mobile.rendering.views.AdViewManagerListener;
import org.prebid.mobile.rendering.views.base.BaseAdView;
import org.prebid.mobile.rendering.views.interstitial.DaroFullscreenChromeView;
import org.prebid.mobile.rendering.views.interstitial.InterstitialVideo;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Internal view for {@link InterstitialAdUnit}.
 */
public class InterstitialView extends BaseAdView {

    private static final String TAG = InterstitialView.class.getSimpleName();

    private InterstitialViewListener listener;
    protected InterstitialVideo interstitialVideo;
    private boolean displayNotificationDeferred;

    @Override
    protected void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);

        DaroFullscreenChromeView daroChromeView = findDaroChromeView();
        if (daroChromeView != null) {
            // Insets arrive after the configuration callback, on the dialog window.
            daroChromeView.requestApplyInsets();
            return;
        }

        List<View> views = Arrays.asList(
            findViewById(R.id.iv_close_interstitial),
            findViewById(R.id.iv_skip),
            findViewById(R.id.rl_count_down),
            findViewById(R.id.tv_learn_more)
        );

        for (View view : views) {
            InsetsUtils.resetMargins(view);
            InsetsUtils.addCutoutAndNavigationInsets(view);
        }
    }

    //region ========== Listener Area
    private final AdViewManagerListener onAdViewManagerListener = new AdViewManagerListener() {
        @Override
        public void adLoaded(final AdDetails adDetails) {
            listener.onAdLoaded(InterstitialView.this, adDetails);
        }

        @Override
        public void viewReadyForImmediateDisplay(View view) {
            if (adViewManager.isNotShowingEndCard() && !displayNotificationDeferred) {
                listener.onAdDisplayed(InterstitialView.this);
            }

            removeAllViews();

            addView(view);
        }

        @Override
        public void failedToLoad(AdException error) {
            notifyErrorListeners(error);
        }

        @Override
        public void adCompleted() {
            listener.onAdCompleted(InterstitialView.this);

            if (interstitialVideo != null && interstitialVideo.shouldShowCloseButtonOnComplete()) {
                interstitialVideo.changeCloseViewVisibility(View.VISIBLE);
            }
        }

        @Override
        public void creativeClicked(String url) {
            listener.onAdClicked(InterstitialView.this);
        }

        @Override
        public void creativeInterstitialClosed() {
            handleActionClose();
        }
    };
    //endregion ========== Listener Area

    public InterstitialView(Context context) throws AdException {
        super(context);
        init();
    }

    public void setPubBackGroundOpacity(float opacity) {
        interstitialManager.getInterstitialDisplayProperties().setPubBackGroundOpacity(opacity);
    }

    public void loadAd(
        AdUnitConfiguration adUnitConfiguration,
        BidResponse bidResponse
    ) {
        adViewManager.loadBidTransaction(adUnitConfiguration, bidResponse);
    }

    public void loadVastAd(
        AdUnitConfiguration adUnitConfiguration,
        String vastXml
    ) {
        adViewManager.loadVideoTransaction(adUnitConfiguration, vastXml);
    }

    public void loadHtmlAd(
        AdUnitConfiguration adUnitConfiguration,
        String html,
        int width,
        int height
    ) {
        loadHtmlAd(adUnitConfiguration, html, width, height, Collections.emptyList());
    }

    public void loadHtmlAd(
        AdUnitConfiguration adUnitConfiguration,
        String html,
        int width,
        int height,
        List<OmAdSessionManager.NativeDisplayVerificationResource> omidVerificationResources
    ) {
        adUnitConfiguration.setAdFormat(AdFormat.INTERSTITIAL);
        adUnitConfiguration.addSize(new AdSize(width, height));
        adUnitConfiguration.setInterstitialSize(width, height);

        CreativeModel model = new CreativeModel(
            TrackingManager.getInstance(),
            new OmEventTracker(),
            adUnitConfiguration
        );
        model.setName("HTML");
        model.setHtml(html);
        model.setWidth(width);
        model.setHeight(height);
        model.setRequireImpressionUrl(false);
        model.setNativeDisplayVerificationResources(omidVerificationResources);

        CreativeModelsMaker.Result result = new CreativeModelsMaker.Result();
        result.transactionState = "daro-fullscreen-display";
        result.loaderIdentifier = "daro-fullscreen-display";
        result.creativeModels = Collections.singletonList(model);

        adViewManager.loadCreativeModels(adUnitConfiguration, result);
    }

    public void showHtmlAsInterstitial() {
        if (!(getContext() instanceof Activity)) {
            notifyErrorListeners(new AdException(
                AdException.INTERNAL_ERROR,
                "Interstitial failed to show: context is not an Activity"
            ));
            return;
        }

        showHtmlAsInterstitial((Activity) getContext());
    }

    public void showHtmlAsInterstitial(@NonNull Activity activity) {
        if (adViewManager.getAdConfiguration().isDaroFullscreenRenderer()) {
            interstitialManager.setDaroPresentationActivity(activity);
        }
        try {
            displayNotificationDeferred = true;
            interstitialManager.configureInterstitialProperties(adViewManager.getAdConfiguration());
            interstitialManager.displayAdViewInInterstitial(activity, InterstitialView.this);
            listener.onAdDisplayed(InterstitialView.this);
        } catch (final Exception e) {
            LogUtil.error(TAG, "HTML interstitial failed to show:" + Log.getStackTraceString(e));
            notifyErrorListeners(new AdException(AdException.INTERNAL_ERROR, e.getMessage()));
        } finally {
            displayNotificationDeferred = false;
        }
    }

    public void setInterstitialViewListener(InterstitialViewListener listener) {
        this.listener = listener;
    }

    public void setDaroDialogListener(@Nullable DaroPrebidDialogListener dialogListener) {
        interstitialManager.setDaroDialogListener(dialogListener);
    }

    @Override
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (interstitialVideo != null) {
            if (!hasWindowFocus) {
                interstitialVideo.pauseVideo();
            } else {
                interstitialVideo.resumeVideo();
            }
        }
    }

    @Override
    public void destroy() {
        // Because user can click back, even before the adview is created.
        // so, activity's destroy() calling adview's destry should not crash
        super.destroy();

        dismissInterstitialAfterFailure();
    }

    public void showAsInterstitialFromRoot() {
        try {
            interstitialManager.configureInterstitialProperties(adViewManager.getAdConfiguration());
            interstitialManager.displayAdViewInInterstitial(getContext(), InterstitialView.this);
        } catch (final Exception e) {
            LogUtil.error(TAG, "Interstitial failed to show:" + Log.getStackTraceString(e));
            notifyErrorListeners(new AdException(AdException.INTERNAL_ERROR, e.getMessage()));
        }
    }

    public void showVideoAsInterstitial() {
        showVideoAsInterstitial(getContext());
    }

    public void showVideoAsInterstitial(@NonNull Activity activity) {
        showVideoAsInterstitial((Context) activity);
    }

    private void showVideoAsInterstitial(Context context) {
        try {
            final AdUnitConfiguration adConfiguration = adViewManager.getAdConfiguration();
            if (adConfiguration.isDaroFullscreenRenderer() && context instanceof Activity) {
                interstitialManager.setDaroPresentationActivity((Activity) context);
            }
            interstitialManager.configureInterstitialProperties(adConfiguration);
            interstitialVideo = createInterstitialVideo(context, adConfiguration);
            interstitialVideo.setHasEndCard(adViewManager.hasNextCreative());
            interstitialVideo.setDialogListener(this::handleDialogEvent);
            interstitialVideo.show();
        } catch (final Exception e) {
            LogUtil.error(TAG, "Video interstitial failed to show:" + Log.getStackTraceString(e));
            dismissInterstitialAfterFailure();
            notifyErrorListeners(new AdException(AdException.INTERNAL_ERROR, e.getMessage()));
        }
    }

    @VisibleForTesting
    protected InterstitialVideo createInterstitialVideo(Context context, AdUnitConfiguration configuration) {
        return new InterstitialVideo(context, this, interstitialManager, configuration);
    }

    public void closeInterstitialVideo() {
        if (interstitialVideo != null) {
            if (interstitialVideo.isShowing()) {
                interstitialVideo.close();
            }
            interstitialVideo = null;
        }
    }

    public void dismissInterstitialAfterFailure() {
        if (interstitialVideo != null) {
            InterstitialVideo failedVideo = interstitialVideo;
            interstitialVideo = null;
            failedVideo.removeViews();
            failedVideo.dispose();
        }
        interstitialManager.dismissInterstitialAfterFailure();
    }

    public void hideInterstitialVideo() {
        if (interstitialVideo != null) {
            InterstitialVideo completedVideo = interstitialVideo;
            interstitialVideo = null;
            completedVideo.dispose();
        }
    }

    @Override
    protected void init() throws AdException {
        try {
            super.init();
            setAdViewManagerValues();
            registerEventBroadcast();
        } catch (Exception e) {
            throw new AdException(AdException.INIT_ERROR, "AdView initialization failed: " + Log.getStackTraceString(e));
        }
    }

    @Override
    protected void notifyErrorListeners(final AdException adException) {
        if (listener != null) {
            listener.onAdFailed(InterstitialView.this, adException);
        }
    }

    @Override
    protected void handleBroadcastAction(String action) {
        if (IntentActions.ACTION_BROWSER_CLOSE.equals(action)) {
            listener.onAdClickThroughClosed(InterstitialView.this);
        }
    }

    protected void setAdViewManagerValues() throws AdException {
        adViewManager = new AdViewManager(getContext(), onAdViewManagerListener, this, interstitialManager);
        AdUnitConfiguration adConfiguration = adViewManager.getAdConfiguration();
        adConfiguration.setAutoRefreshDelay(0);
    }

    protected InternalFriendlyObstruction[] formInterstitialObstructionsArray() {
        InternalFriendlyObstruction[] obstructionArray = new InternalFriendlyObstruction[9];

        View closeInterstitial = findDaroControl(R.id.iv_close_interstitial);
        View skipInterstitial = findDaroControl(R.id.iv_skip);
        View countDownTimer = findDaroControl(R.id.rl_count_down);
        View actionButton = findDaroControl(R.id.tv_learn_more);
        View soundButton = findDaroControl(R.id.iv_sound_interstitial);
        View rewardToast = findDaroControl(R.id.daro_reward_toast);
        View adBadge = findDaroControl(R.id.daro_ad_badge);
        View adChoice = findDaroControl(R.id.daro_ad_choice);

        obstructionArray[0] = new InternalFriendlyObstruction(closeInterstitial, InternalFriendlyObstruction.Purpose.CLOSE_AD, null);
        obstructionArray[1] = new InternalFriendlyObstruction(skipInterstitial, InternalFriendlyObstruction.Purpose.CLOSE_AD, null);
        obstructionArray[2] = new InternalFriendlyObstruction(countDownTimer, InternalFriendlyObstruction.Purpose.VIDEO_CONTROLS, "Reward progress");
        obstructionArray[3] = new InternalFriendlyObstruction(actionButton, InternalFriendlyObstruction.Purpose.OTHER, "Action button");

        View navigationAnchor = closeInterstitial != null
            ? closeInterstitial
            : skipInterstitial != null ? skipInterstitial : soundButton;
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP && navigationAnchor != null) {
            View dialogRoot = navigationAnchor.getRootView();
            View navigationBar = dialogRoot.findViewById(android.R.id.navigationBarBackground);
            obstructionArray[4] = new InternalFriendlyObstruction(navigationBar, InternalFriendlyObstruction.Purpose.OTHER, "Bottom navigation bar");
        } else {
            obstructionArray[4] = null;
        }
        obstructionArray[5] = new InternalFriendlyObstruction(soundButton, InternalFriendlyObstruction.Purpose.VIDEO_CONTROLS, "Sound control");
        obstructionArray[6] = new InternalFriendlyObstruction(rewardToast, InternalFriendlyObstruction.Purpose.VIDEO_CONTROLS, "Reward status");
        obstructionArray[7] = new InternalFriendlyObstruction(adBadge, InternalFriendlyObstruction.Purpose.OTHER, "Daro ad badge");
        obstructionArray[8] = new InternalFriendlyObstruction(adChoice, InternalFriendlyObstruction.Purpose.OTHER, "AdChoices");

        return obstructionArray;
    }

    private View findDaroControl(int id) {
        View view = findViewById(id);
        if (view != null) {
            return view;
        }

        DaroFullscreenChromeView daroChromeView = findDaroChromeView();
        return daroChromeView != null ? daroChromeView.findViewById(id) : null;
    }

    private DaroFullscreenChromeView findDaroChromeView() {
        DaroFullscreenChromeView daroChromeView = findViewById(R.id.daro_fullscreen_chrome);
        if (daroChromeView != null) {
            return daroChromeView;
        }

        return interstitialVideo != null ? interstitialVideo.getDaroFullscreenChromeView() : null;
    }

    private void handleDialogEvent(DialogEventListener.EventType eventType) {
        if (eventType == DialogEventListener.EventType.SHOWN) {
            adViewManager.addObstructions((formInterstitialObstructionsArray()));
        } else if (eventType == DialogEventListener.EventType.CLOSED) {
            handleActionClose();
        } else if (eventType == DialogEventListener.EventType.MUTE) {
            // The dialog sends MUTE and UNMUTE on the user's taps on the sound button,
            // which VAST tracks as mute and unmute events
            adViewManager.mute();
            adViewManager.trackVideoEvent(VideoAdEvent.Event.AD_MUTE);
        } else if (eventType == DialogEventListener.EventType.UNMUTE) {
            adViewManager.unmute();
            adViewManager.trackVideoEvent(VideoAdEvent.Event.AD_UNMUTE);
        }
    }

    private void handleActionClose() {
        if (adViewManager.isInterstitialClosed()) {
            adViewManager.trackCloseEvent();
            return;
        }

        adViewManager.resetTransactionState();

        listener.onAdClosed(InterstitialView.this);
    }

}
