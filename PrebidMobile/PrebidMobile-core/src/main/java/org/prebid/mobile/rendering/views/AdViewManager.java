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

package org.prebid.mobile.rendering.views;

import android.content.Context;
import android.os.Build;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.Nullable;
import org.prebid.mobile.LogUtil;
import org.prebid.mobile.api.data.AdFormat;
import org.prebid.mobile.api.exceptions.AdException;
import org.prebid.mobile.api.rendering.InterstitialView;
import org.prebid.mobile.configuration.AdUnitConfiguration;
import org.prebid.mobile.core.R;
import org.prebid.mobile.daro.DaroBannerCompanionCreative;
import org.prebid.mobile.daro.DaroBannerCompanionModel;
import org.prebid.mobile.rendering.listeners.CreativeResolutionListener;
import org.prebid.mobile.rendering.bidding.data.bid.BidResponse;
import org.prebid.mobile.rendering.interstitial.DialogEventListener;
import org.prebid.mobile.rendering.listeners.CreativeImpressionListener;
import org.prebid.mobile.rendering.listeners.CreativeViewListener;
import org.prebid.mobile.rendering.loading.CreativeFactory;
import org.prebid.mobile.rendering.loading.Transaction;
import org.prebid.mobile.rendering.loading.TransactionManager;
import org.prebid.mobile.rendering.loading.TransactionManagerListener;
import org.prebid.mobile.rendering.models.AbstractCreative;
import org.prebid.mobile.rendering.models.AdDetails;
import org.prebid.mobile.rendering.models.CreativeModelsMaker;
import org.prebid.mobile.rendering.models.HTMLCreative;
import org.prebid.mobile.rendering.models.internal.InternalFriendlyObstruction;
import org.prebid.mobile.rendering.models.internal.InternalPlayerState;
import org.prebid.mobile.rendering.utils.helpers.Utils;
import org.prebid.mobile.rendering.video.VideoAdEvent;
import org.prebid.mobile.rendering.video.VideoCreative;
import org.prebid.mobile.rendering.video.VideoCreativeModel;
import org.prebid.mobile.rendering.video.VideoCreativeView;
import org.prebid.mobile.rendering.views.interstitial.InterstitialManager;

import java.lang.ref.WeakReference;
import java.util.List;

public class AdViewManager implements CreativeViewListener, CreativeImpressionListener, TransactionManagerListener {

    private static final String TAG = AdViewManager.class.getSimpleName();

    private boolean builtInVideoFirstStart = true;
    private long lifecycleGeneration;

    private final InterstitialManager interstitialManager;

    private AdUnitConfiguration adConfiguration = new AdUnitConfiguration();
    private TransactionManager transactionManager;
    private WeakReference<Context> contextReference;
    private ViewGroup adView;
    private AdViewManagerListener adViewListener;
    private AbstractCreative currentCreative;
    // The end card is shown through the interstitial display delegate; currentCreative still points at the video.
    private AbstractCreative displayedEndCardCreative;
    private AbstractCreative lastCreativeShown;
    private DaroBannerCompanionCreative bannerCompanion;
    private boolean bannerVideoCompleted;
    private boolean bannerCompanionShown;
    private VideoCreativeModel bannerVideoModel;
    // Host control (AdChoices) that must be a friendly obstruction of every OM session this manager creates.
    @Nullable private InternalFriendlyObstruction daroPersistentObstruction;
    private boolean daroOmSessionLive;

    private AdViewManagerInterstitialDelegate delegate = new AdViewManagerInterstitialDelegate() {
        @Override
        public void showInterstitial() {
            show();
        }

        @Override
        public boolean handleVideoInterstitialClose(Runnable onEndCardShown) {
            return handleDaroFullscreenVideoClose(onEndCardShown);
        }

        @Override
        public boolean handleVideoInterstitialSkip(Runnable onEndCardShown) {
            return handleDaroFullscreenVideoSkip(onEndCardShown);
        }

        @Override
        public void addFriendlyObstruction(View view, String description) {
            AbstractCreative target = displayedEndCardCreative != null ? displayedEndCardCreative : currentCreative;
            if (target != null) {
                target.addOmFriendlyObstruction(
                        new InternalFriendlyObstruction(view, InternalFriendlyObstruction.Purpose.OTHER, description));
            }
        }
    };

    public AdViewManager(
            Context context,
            AdViewManagerListener adViewListener,
            ViewGroup adView,
            InterstitialManager interstitialManager
    ) throws AdException {

        if (context == null) {
            throw new AdException(AdException.INTERNAL_ERROR, "Context is null");
        }

        if (adViewListener == null) {
            throw new AdException(AdException.INTERNAL_ERROR, "AdViewManagerListener is null");
        }

        contextReference = new WeakReference<>(context);
        this.adView = adView;
        this.adViewListener = adViewListener;
        transactionManager = new TransactionManager(context, this, interstitialManager);
        this.interstitialManager = interstitialManager;
        this.interstitialManager.setAdViewManagerInterstitialDelegate(delegate);
    }

    @Override
    public void onFetchingCompleted(Transaction transaction) {
        processTransaction(transaction);
    }

    @Override
    public void onFetchingFailed(AdException exception) {
        LogUtil.error(TAG, "There was an error fetching an ad " + exception.toString());
        adViewListener.failedToLoad(exception);
    }

    @Override
    public void creativeWasClicked(AbstractCreative creative, String url) {
        adViewListener.creativeClicked(url);
    }

    @Override
    public void creativeInterstitialDidClose(AbstractCreative creative) {
        Transaction currentTransaction = transactionManager.getCurrentTransaction();
        if (creative.isDisplay() && creative.isEndCard()) {

            // Call ad close event for video tracking event
            currentTransaction.getCreativeFactories().get(0)
                              .getCreative().trackVideoEvent(VideoAdEvent.Event.AD_CLOSE);
        }

        // Transaction is complete
        resetTransactionState();

        adViewListener.creativeInterstitialClosed();
    }

    @Override
    public void creativeDidExpand(AbstractCreative creative) {
        adViewListener.creativeExpanded();
    }

    @Override
    public void creativeDidCollapse(AbstractCreative creative) {
        adViewListener.creativeCollapsed();
    }

    @Override
    public void creativeInterstitialDialogShown(ViewGroup rootViewGroup) {
        addHtmlInterstitialObstructions(rootViewGroup);
    }

    @Override
    public void creativeMuted(AbstractCreative creative) {
        adViewListener.creativeMuted();
    }

    @Override
    public void creativeUnMuted(AbstractCreative creative) {
        adViewListener.creativeUnMuted();
    }

    @Override
    public void creativePaused(AbstractCreative creative) {
        adViewListener.creativePaused();
    }

    @Override
    public void creativeResumed(AbstractCreative creative) {
        adViewListener.creativeResumed();
    }

    @Override
    public void creativeDidComplete(AbstractCreative creative) {
        // NOTE: This is currently hard-wired to work for video + end card only
        //       To truly support continuous ads in a queue, there would need to be significant changes
        //       in the display layer logic
        // Closing a Daro fullscreen video can synchronously destroy its SDK listener.
        // Deliver completion while that listener is still active.
        boolean completionSentBeforeClose = creative.isVideo()
                && adConfiguration != null
                && adConfiguration.isDaroFullscreenRenderer()
                && !isDaroFullscreenVideoSkip(creative);
        if (completionSentBeforeClose) {
            long generation = lifecycleGeneration;
            adViewListener.adCompleted();
            if (generation != lifecycleGeneration) {
                return;
            }
        }
        if (creative.isVideo()) {
            long generation = lifecycleGeneration;
            handleVideoCreativeComplete(creative);
            if (generation != lifecycleGeneration) return;
        }

        // Clean up on refresh
        if (creative.isDisplay()) {
            resetTransactionState();
        }

        if (!completionSentBeforeClose && !isDaroFullscreenVideoSkip(creative)) {
            adViewListener.adCompleted();
        }

        // If banner refresh enabled and another ad is available, show that ad
        if (isAutoDisplayOnLoad() && transactionManager.hasTransaction()) {
            show();
        }
    }

    public void resetTransactionState() {
        lifecycleGeneration++;
        daroOmSessionLive = false;
        displayedEndCardCreative = null;
        destroyBannerCompanion();
        hide();
        transactionManager.resetState();
    }

    public void hide() {
        if (currentCreative == null) {
            return;
        }

        if (adView != null && adView.indexOfChild(currentCreative.getCreativeView()) != -1) {
            adView.removeView(currentCreative.getCreativeView());
            currentCreative = null;
        }
    }

    public void setAdVisibility(int visibility) {
        if (currentCreative == null) {
            LogUtil.debug(
                    TAG,
                    "setAdVisibility(): Skipping creative window focus notification. currentCreative is null"
            );
            return;
        }

        if (Utils.isScreenVisible(visibility)) {
            //handles resuming of show timer for auid ads & video resume for video ads
            currentCreative.handleAdWindowFocus();
        } else {
            //handles pausing of show timer for auid ads & video pause for video ads
            currentCreative.handleAdWindowNoFocus();
        }
    }

    public AdUnitConfiguration getAdConfiguration() {
        return adConfiguration;
    }

    public boolean isAutoDisplayOnLoad() {
        if (adView instanceof org.prebid.mobile.api.rendering.VideoView
            && ((org.prebid.mobile.api.rendering.VideoView) adView).isPrepareStillFrameEnabled()) {
            return false;
        }
        boolean result = adConfiguration.isAdType(AdFormat.BANNER);
        if (builtInVideoFirstStart) {
            builtInVideoFirstStart = false;
            result = result || adConfiguration.isBuiltInVideo();
        }
        return result;
    }

    public void destroy() {
        lifecycleGeneration++;
        daroOmSessionLive = false;
        daroPersistentObstruction = null;
        displayedEndCardCreative = null;
        destroyBannerCompanion();
        if (transactionManager != null) {
            transactionManager.destroy();
        }
        if (interstitialManager != null) {
            interstitialManager.destroy();
        }
        if (currentCreative != null) {
            currentCreative.destroy();
        }
    }

    public void pause() {
        if (currentCreative != null) {
            currentCreative.pause();
        }
    }

    public void resume() {
        if (currentCreative != null) {
            currentCreative.resume();
        }
    }

    public void mute() {
        if (currentCreative != null) {
            currentCreative.mute();
        }
    }

    public void unmute() {
        if (currentCreative != null) {
            currentCreative.unmute();
        }
    }

    public boolean isNotShowingEndCard() {
        if (bannerCompanionShown) return false;
        return currentCreative != null && (!(currentCreative.isDisplay()) || !currentCreative.isEndCard());
    }

    public boolean hasEndCard() {
        if (bannerCompanionShown) return true;
        return currentCreative != null && currentCreative.isDisplay();
    }

    public boolean hasNextCreative() {
        return transactionManager.hasNextCreative();
    }

    public void updateAdView(View view) {
        currentCreative.updateAdView(view);
    }

    public void trackVideoStateChange(InternalPlayerState state) {
        currentCreative.trackVideoStateChange(state);
    }

    public boolean canShowFullScreen() {
        return currentCreative != null && currentCreative.isBuiltInVideo();
    }

    public void returnFromVideo(View callingView) {
        if (currentCreative != null && currentCreative.isBuiltInVideo()) {
            View creativeView = currentCreative.getCreativeView();
            if (creativeView instanceof VideoCreativeView && currentCreative.isVideo()) {
                VideoCreativeView videoCreativeView = (VideoCreativeView) creativeView;
                VideoCreative videoCreative = (VideoCreative) currentCreative;
                videoCreativeView.hideCallToAction();
                videoCreativeView.mute();
                videoCreative.updateAdView(callingView);
                videoCreative.onPlayerStateChanged(InternalPlayerState.NORMAL);
            }
        }
    }

    public boolean isPlaying() {
        return currentCreative != null && currentCreative.isPlaying();
    }

    public boolean isInterstitialClosed() {
        return currentCreative != null && currentCreative.isInterstitialClosed();
    }

    public void trackCloseEvent() {
        if (currentCreative != null) {
            currentCreative.trackVideoEvent(VideoAdEvent.Event.AD_CLOSE);
        }
    }

    public void trackVideoEvent(VideoAdEvent.Event event) {
        if (currentCreative != null) {
            currentCreative.trackVideoEvent(event);
        }
    }

    public long getMediaDuration() {
        return currentCreative != null ? currentCreative.getMediaDuration() : 0;
    }

    public long getSkipOffset() {
        int sscOffset = adConfiguration.getVideoSkipOffset();
        if (sscOffset >= 0) {
            return sscOffset;
        }

        return currentCreative != null ? currentCreative.getVideoSkipOffset() : AdUnitConfiguration.SKIP_OFFSET_NOT_ASSIGNED;
    }

    public void addObstructions(InternalFriendlyObstruction... friendlyObstructions) {
        if (friendlyObstructions == null || friendlyObstructions.length == 0) {
            LogUtil.debug(TAG, "addObstructions(): Failed. Obstructions list is empty or null");
            return;
        }

        if (currentCreative == null) {
            LogUtil.debug(TAG, "addObstructions(): Failed. Current creative is null.");
            return;
        }

        for (InternalFriendlyObstruction friendlyObstruction : friendlyObstructions) {
            currentCreative.addOmFriendlyObstruction(friendlyObstruction);
        }
    }

    /**
     * Keeps one host-owned view registered as a friendly obstruction of this manager's OM session. It is
     * applied to the session being created for each transaction, and immediately when a session is already
     * live. Passing null forgets the view for later sessions.
     */
    public void setDaroPersistentObstruction(@Nullable View view, @Nullable String description) {
        InternalFriendlyObstruction previous = daroPersistentObstruction;
        if (previous != null && previous.getView() == view) {
            return;
        }
        daroPersistentObstruction = view == null
                ? null
                : new InternalFriendlyObstruction(view, InternalFriendlyObstruction.Purpose.OTHER, description);
        applyDaroPersistentObstruction();
    }

    private void applyDaroPersistentObstruction() {
        if (daroPersistentObstruction != null && daroOmSessionLive && currentCreative != null) {
            currentCreative.addOmFriendlyObstruction(daroPersistentObstruction);
        }
    }

    public void show() {
        if (isPlaying()) {
            LogUtil.debug(TAG, "Video already playing. Ignoring new start.");
            return;
        }

        if (!isCreativeResolved()) {
            LogUtil.debug(TAG, "Couldn't proceed show(): Video or HTML is not resolved.");
            return;
        }
        AbstractCreative creative = transactionManager.getCurrentCreative();
        if (creative == null) {
            LogUtil.error(TAG, "Show called with no ad");
            return;
        }
        // Display current creative
        currentCreative = creative;

        currentCreative.setCreativeViewListener(this);
        handleCreativeDisplay();
    }

    public void loadBidTransaction(AdUnitConfiguration adConfiguration, BidResponse bidResponse) {
        lifecycleGeneration++;
        this.adConfiguration = adConfiguration;
        resetTransactionState();
        transactionManager.fetchBidTransaction(adConfiguration, bidResponse);
    }

    public void loadVideoTransaction(AdUnitConfiguration adConfiguration, String vastXml) {
        lifecycleGeneration++;
        this.adConfiguration = adConfiguration;
        resetTransactionState();
        transactionManager.fetchVideoTransaction(adConfiguration, vastXml);
    }

    public void loadCreativeModels(AdUnitConfiguration adConfiguration, CreativeModelsMaker.Result result) {
        lifecycleGeneration++;
        this.adConfiguration = adConfiguration;
        resetTransactionState();

        if (result == null) {
            adViewListener.failedToLoad(new AdException(
                    AdException.INTERNAL_ERROR,
                    "loadCreativeModels - Result is null"
            ));
            return;
        }

        transactionManager.onCreativeModelReady(result);
    }

    private void handleVideoCreativeComplete(AbstractCreative creative) {
        if (DaroBannerCompanionModel.isInBanner(adConfiguration)) {
            long generation = lifecycleGeneration;
            bannerVideoCompleted = true;
            adViewListener.videoCreativePlaybackFinished();
            if (generation == lifecycleGeneration) showBannerCompanionIfReady();
            return;
        }
        if (adView instanceof org.prebid.mobile.api.rendering.VideoView
            && ((org.prebid.mobile.api.rendering.VideoView) adView).isPrepareStillFrameEnabled()) {
            adViewListener.videoCreativePlaybackFinished();
            return;
        }
        Transaction transaction = transactionManager.getCurrentTransaction();
        boolean isBuiltInVideo = creative.isBuiltInVideo();
        if (shouldSuppressDaroRewardedAutoEndCard()) {
            adViewListener.videoCreativePlaybackFinished();
            return;
        }

        if (shouldUseDaroEndCardHandoff()) {
            displayNextEndCardCreative(this::hideInterstitialVideo);
            adViewListener.videoCreativePlaybackFinished();
            return;
        }

        closeInterstitial();

        if (transactionManager.hasNextCreative() && adView != null) {

            transactionManager.incrementCreativesCounter();

            // Assuming the next creative is an HTMLCreative
            HTMLCreative endCardCreative = (HTMLCreative) transaction.getCreativeFactories().get(1).getCreative();
            if (isBuiltInVideo) {
                interstitialManager.displayVideoAdViewInInterstitial(contextReference.get(), adView);
            } else {
                interstitialManager.setInterstitialDisplayDelegate(endCardCreative);
                displayedEndCardCreative = endCardCreative;
                interstitialManager.displayAdViewInInterstitial(contextReference.get(), adView);
            }
        }
        adViewListener.videoCreativePlaybackFinished();
    }

    private boolean shouldSuppressDaroRewardedAutoEndCard() {
        return shouldUseDaroEndCardHandoff()
                && adConfiguration.isRewarded();
    }

    private boolean isDaroFullscreenVideoSkip(AbstractCreative creative) {
        return adConfiguration != null
                && adConfiguration.isDaroFullscreenRenderer()
                && creative instanceof VideoCreative
                && ((VideoCreative) creative).wasSkipped();
    }

    private boolean shouldUseDaroEndCardHandoff() {
        return adConfiguration != null
                && adConfiguration.isDaroFullscreenRenderer()
                && transactionManager.hasNextCreative();
    }

    private boolean handleDaroFullscreenVideoClose(Runnable onEndCardShown) {
        if (!shouldUseDaroEndCardHandoff()) {
            return false;
        }

        displayNextEndCardCreative(onEndCardShown);
        return true;
    }

    private boolean handleDaroFullscreenVideoSkip(Runnable onEndCardShown) {
        if (adConfiguration == null
                || !adConfiguration.isDaroFullscreenRenderer()
                || transactionManager == null) {
            return false;
        }

        AbstractCreative creative = transactionManager.getCurrentCreative();
        if (!(creative instanceof VideoCreative)) {
            return false;
        }

        boolean requiresRewardedEndCardHandoff = shouldSuppressDaroRewardedAutoEndCard();
        ((VideoCreative) creative).skip();
        if (requiresRewardedEndCardHandoff) {
            displayNextEndCardCreative(onEndCardShown);
        }
        return true;
    }

    private void displayNextEndCardCreative(Runnable onEndCardShown) {
        Transaction transaction = transactionManager.getCurrentTransaction();
        if (transaction == null || adView == null) {
            return;
        }

        AbstractCreative currentVideoCreative = transactionManager.getCurrentCreative();
        if (currentVideoCreative != null) {
            currentVideoCreative.destroy();
        }

        transactionManager.incrementCreativesCounter();

        HTMLCreative endCardCreative = (HTMLCreative) transaction.getCreativeFactories().get(1).getCreative();
        interstitialManager.setInterstitialDisplayDelegate(endCardCreative);
        displayedEndCardCreative = endCardCreative;
        try {
            interstitialManager.displayAdViewInInterstitial(contextReference.get(), adView, eventType -> {
                if (eventType == DialogEventListener.EventType.SHOWN && onEndCardShown != null) {
                    onEndCardShown.run();
                }
            });
        } catch (RuntimeException error) {
            LogUtil.error(TAG, "Daro companion failed to show: " + Log.getStackTraceString(error));
            if (adView instanceof org.prebid.mobile.api.rendering.InterstitialView) {
                ((org.prebid.mobile.api.rendering.InterstitialView) adView).dismissInterstitialAfterFailure();
            } else {
                interstitialManager.dismissInterstitialAfterFailure();
            }
            interstitialManager.interstitialAdClosed();
        }
    }

    private void handleCreativeDisplay() {
        View creativeView = currentCreative.getCreativeView();
        if (creativeView == null) {
            LogUtil.error(TAG, "Creative has no view");
            return;
        }

        if (adConfiguration.isAdType(AdFormat.BANNER)) {
            if (!currentCreative.equals(lastCreativeShown)) {
                displayCreative(creativeView);
            }
            lastCreativeShown = currentCreative;
            return;
        }
        displayCreative(creativeView);
    }

    @Override
    public void creativeDidTrackImpression(AbstractCreative creative) {
        if (creative.equals(currentCreative) && creative != bannerCompanion) {
            adViewListener.adDisplayed();
        }
    }

    private void displayCreative(View creativeView) {
        currentCreative.display();
        prepareBannerCompanion();
        adViewListener.viewReadyForImmediateDisplay(creativeView);
    }

    private void prepareBannerCompanion() {
        prepareBannerCompanion(null);
    }

    private void prepareBannerCompanion(Runnable requiredReady) {
        if (!DaroBannerCompanionModel.isInBanner(adConfiguration) || bannerCompanion != null
                || !(currentCreative.getCreativeModel() instanceof VideoCreativeModel)) return;
        DaroBannerCompanionModel model = ((VideoCreativeModel) currentCreative.getCreativeModel()).getBannerCompanion();
        if (model == null) return;
        final long generation = lifecycleGeneration;
        bannerVideoModel = (VideoCreativeModel) currentCreative.getCreativeModel();
        try {
            bannerCompanion = new DaroBannerCompanionCreative(contextReference.get(), model);
            bannerCompanion.setCreativeViewListener(this);
            bannerCompanion.setResolutionListener(new CreativeResolutionListener() {
                @Override public void creativeReady(AbstractCreative creative) {
                    if (generation != lifecycleGeneration) return;
                    if (requiredReady != null) requiredReady.run();
                    else showBannerCompanionIfReady();
                }
                @Override public void creativeFailed(AdException error) {
                    // Keep the ended video surface. Never fail a successfully loaded video for an optional image.
                    if (generation != lifecycleGeneration) return;
                    if (bannerCompanion != null) bannerCompanion.destroy();
                    if (requiredReady != null) adViewListener.failedToLoad(error);
                }
            });
            bannerCompanion.load();
        } catch (AdException error) {
            model.trackLoadFailure();
            if (bannerCompanion != null) bannerCompanion.destroy();
            if (requiredReady != null) adViewListener.failedToLoad(error);
        }
    }

    private void showBannerCompanionIfReady() {
        if (!bannerVideoCompleted || bannerCompanionShown || bannerCompanion == null
                || !bannerCompanion.isResolved() || adView == null) return;
        bannerCompanionShown = true;
        AbstractCreative video = currentCreative;
        DaroBannerCompanionCreative companion = bannerCompanion;
        long generation = lifecycleGeneration;
        // Video completion has already been tracked. End its OM session before removing its view.
        Transaction transaction = transactionManager.getCurrentTransaction();
        if (transaction != null) transaction.stopOmAdSession();
        currentCreative = companion;
        adViewListener.viewReadyForImmediateDisplay(companion.getCreativeView());
        if (generation != lifecycleGeneration) return;
        companion.display();
        if (video != null) video.destroy();
    }

    private void destroyBannerCompanion() {
        if (bannerCompanionShown && bannerVideoModel != null) {
            bannerVideoModel.trackVideoEvent(VideoAdEvent.Event.AD_CLOSELINEAR);
        }
        bannerVideoModel = null;
        if (bannerCompanion != null) bannerCompanion.destroy();
        bannerCompanion = null;
        bannerVideoCompleted = false;
        bannerCompanionShown = false;
    }

    public void prepareVideoStillFrame(Runnable onReady) {
        View view = currentCreative == null ? null : currentCreative.getCreativeView();
        if (!(view instanceof VideoCreativeView)) {
            adViewListener.failedToLoad(new AdException(AdException.INTERNAL_ERROR, "Missing video creative"));
            return;
        }
        // Attach the surface before preparing; display() starts playback and tracking.
        adViewListener.viewReadyForImmediateDisplay(view);
        ((VideoCreativeView) view).prepareStillFrame(onReady);
    }

    private boolean isCreativeResolved() {
        if (currentCreative != null && !currentCreative.isResolved()) {
            adViewListener.failedToLoad(new AdException(
                    AdException.INTERNAL_ERROR,
                    "Creative has not been resolved yet"
            ));
            return false;
        }
        return true;
    }

    // TODO: 13.08.2020 Remove casts
    private void closeInterstitial() {
        if (adView instanceof InterstitialView) {
            ((InterstitialView) adView).closeInterstitialVideo();
        }
    }

    private void hideInterstitialVideo() {
        if (adView instanceof InterstitialView) {
            ((InterstitialView) adView).hideInterstitialVideo();
        }
    }

    private void handleAutoDisplay() {
        // This should cover all cases. If we don't have a delegate we're in a bad state.
        // If an ad is displaying or we are not to autodisplay, don't show. Otherwise do.
        if (adViewListener != null && (currentCreative != null && isAutoDisplayOnLoad())) {
            show();
        } else {
            LogUtil.debug(TAG, "Ad will be displayed when show is called");
        }
    }

    private void addHtmlInterstitialObstructions(ViewGroup rootViewGroup) {
        if (rootViewGroup == null) {
            LogUtil.debug(TAG, "addHtmlInterstitialObstructions(): rootViewGroup is null.");
            return;
        }
        View closeButtonView = rootViewGroup.findViewById(R.id.iv_close_interstitial);

        InternalFriendlyObstruction[] obstructionArray = new InternalFriendlyObstruction[2];
        obstructionArray[0] = new InternalFriendlyObstruction(closeButtonView, InternalFriendlyObstruction.Purpose.CLOSE_AD, null);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            View dialogRoot = closeButtonView.getRootView();
            View navigationBarView = dialogRoot.findViewById(android.R.id.navigationBarBackground);
            InternalFriendlyObstruction obstruction = new InternalFriendlyObstruction(navigationBarView, InternalFriendlyObstruction.Purpose.OTHER, "Bottom navigation bar");
            obstructionArray[1] = obstruction;
        } else {
            obstructionArray[1] = null;
        }

        addObstructions(obstructionArray);
    }

    private void processTransaction(Transaction transaction) {
        List<CreativeFactory> creativeFactories = transaction.getCreativeFactories();
        if (!creativeFactories.isEmpty()) {
            currentCreative = creativeFactories.get(0).getCreative();
            currentCreative.createOmAdSession();
            daroOmSessionLive = true;
            applyDaroPersistentObstruction();
        }
        if (DaroBannerCompanionModel.isInBanner(adConfiguration)
                && currentCreative != null && currentCreative.getCreativeModel() instanceof VideoCreativeModel) {
            DaroBannerCompanionModel companion = ((VideoCreativeModel) currentCreative.getCreativeModel()).getBannerCompanion();
            if (companion != null && companion.isRequired()) {
                // A required companion must decode before the video is accepted or produces an impression.
                prepareBannerCompanion(() -> notifyTransactionLoaded(transaction));
                return;
            }
        }
        notifyTransactionLoaded(transaction);
    }

    private void notifyTransactionLoaded(Transaction transaction) {
        try {
            final AdDetails adDetails = new AdDetails();
            adDetails.setTransactionId(transaction.getTransactionState());
            adViewListener.adLoaded(adDetails);
            trackAdLoaded();
        }
        catch (Exception e) {
            LogUtil.error(TAG, "adLoaded failed: " + Log.getStackTraceString(e));
        }

        handleAutoDisplay();
    }

    private void trackAdLoaded() {
        if (currentCreative != null) {
            currentCreative.trackAdLoaded();
        }
    }

    public interface AdViewManagerInterstitialDelegate {
        void showInterstitial();

        default void addFriendlyObstruction(View view, String description) {
        }

        default boolean handleVideoInterstitialClose(Runnable onEndCardShown) {
            return false;
        }

        default boolean handleVideoInterstitialSkip(Runnable onEndCardShown) {
            return false;
        }
    }
}
