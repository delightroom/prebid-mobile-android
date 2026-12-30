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

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;
import org.prebid.mobile.api.exceptions.AdException;
import org.prebid.mobile.api.rendering.InterstitialView;
import org.prebid.mobile.api.rendering.VideoView;
import org.prebid.mobile.configuration.AdUnitConfiguration;
import org.prebid.mobile.rendering.loading.CreativeFactory;
import org.prebid.mobile.rendering.loading.Transaction;
import org.prebid.mobile.rendering.loading.TransactionManager;
import org.prebid.mobile.rendering.models.AbstractCreative;
import org.prebid.mobile.rendering.models.AdDetails;
import org.prebid.mobile.rendering.models.CreativeModelsMaker;
import org.prebid.mobile.rendering.models.HTMLCreative;
import org.prebid.mobile.rendering.interstitial.DialogEventListener;
import org.prebid.mobile.rendering.interstitial.rewarded.RewardManager;
import org.prebid.mobile.rendering.models.internal.InternalFriendlyObstruction;
import org.prebid.mobile.rendering.models.internal.InternalPlayerState;
import org.prebid.mobile.rendering.networking.tracking.TrackingManager;
import org.prebid.mobile.rendering.video.*;
import org.prebid.mobile.rendering.views.interstitial.InterstitialManager;
import org.prebid.mobile.test.utils.WhiteBox;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23)
public class AdViewManagerTest {
    private Context context;
    private AdViewManager adViewManager;

    @Mock
    private AdViewManagerListener mockAdViewListener;
    @Mock
    private InterstitialView mockAdView;
    @Mock
    private VideoCreative mockVideoCreative;
    @Mock
    private VideoCreativeView mockVideoCreativeView;
    @Mock
    InterstitialManager mockInterstitialManager;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        context = Robolectric.buildActivity(Activity.class).create().get().getApplicationContext();
        adViewManager = new AdViewManager(context, mockAdViewListener, mockAdView, mockInterstitialManager);
    }

    @Test
    public void testAdViewManager() throws Exception {
        AdViewManagerListener mockAdViewListener = mock(AdViewManagerListener.class);
        InterstitialView mockAdView = mock(InterstitialView.class);

        AdViewManager adViewManager = new AdViewManager(context, mockAdViewListener, mockAdView,
                mockInterstitialManager
        );
        assertNotNull(adViewManager);
    }

    @Test
    public void testAdViewManagerNullAdViewListener() {
        InterstitialView mockAdView = mock(InterstitialView.class);
        AdViewManager adViewManager = null;
        AdException err = null;
        try {
            adViewManager = new AdViewManager(context, null, mockAdView, mockInterstitialManager);
        }
        catch (AdException e) {
            err = e;
        }
        assertNotNull(err);
        assertNull(adViewManager);
        assertEquals(AdException.INTERNAL_ERROR + ": AdViewManagerListener is null", err.getMessage());
    }

    @Test
    public void testAdViewManagerNullParams() {
        InterstitialView mockAdView = mock(InterstitialView.class);
        AdViewManager adViewManager = null;
        AdException err = null;
        try {
            adViewManager = new AdViewManager(context, null, mockAdView, mockInterstitialManager);
        }
        catch (Exception e) {
            err = new AdException(AdException.INTERNAL_ERROR, e.getMessage());
        }
        assertNotNull(err);
        assertNull(adViewManager);
    }

    @Test
    public void showTest() throws Exception {
        AbstractCreative mock = mock(AbstractCreative.class);
        when(mock.getCreativeView()).thenReturn(mock(View.class));

        TransactionManager mockTransactionManager = mock(TransactionManager.class);
        when(mockTransactionManager.getCurrentCreative()).thenReturn(mock);
        WhiteBox.field(AdViewManager.class, "transactionManager").set(adViewManager, mockTransactionManager);

        adViewManager.show();
        verify(mockAdViewListener).viewReadyForImmediateDisplay(any(View.class));
    }

    @Test
    public void whenBannerHtmlNotResolved_Return() throws IllegalAccessException, AdException {
        ViewGroup mockBanner = mock(ViewGroup.class);
        adViewManager = new AdViewManager(context, mockAdViewListener, mockBanner, mock(InterstitialManager.class));

        AbstractCreative mockCreative = mock(AbstractCreative.class);
        when(mockCreative.isDisplay()).thenReturn(true);
        when(mockCreative.isResolved()).thenReturn(false);
        WhiteBox.field(AdViewManager.class, "currentCreative").set(adViewManager, mockCreative);

        TransactionManager mockTransactionManager = mock(TransactionManager.class);
        when(mockTransactionManager.getCurrentCreative()).thenReturn(mockCreative);
        WhiteBox.field(AdViewManager.class, "transactionManager").set(adViewManager, mockTransactionManager);

        ArgumentCaptor exceptionCaptor = ArgumentCaptor.forClass(AdException.class);

        adViewManager.show();
        verify(mockAdViewListener, never()).viewReadyForImmediateDisplay(any(View.class));
        verify(mockAdViewListener).failedToLoad((AdException) exceptionCaptor.capture());
        assertEquals("SDK internal error: Creative has not been resolved yet", ((AdException) exceptionCaptor.getValue()).getMessage());
    }

    @Test
    public void whenInterstitialHtmlNotResolved_Return()
    throws IllegalAccessException {
        AbstractCreative mockCreative = mock(AbstractCreative.class);
        when(mockCreative.isDisplay()).thenReturn(true);
        when(mockCreative.isResolved()).thenReturn(false);
        WhiteBox.field(AdViewManager.class, "currentCreative").set(adViewManager, mockCreative);

        TransactionManager mockTransactionManager = mock(TransactionManager.class);
        when(mockTransactionManager.getCurrentCreative()).thenReturn(mockCreative);
        WhiteBox.field(AdViewManager.class, "transactionManager").set(adViewManager, mockTransactionManager);

        ArgumentCaptor exceptionCaptor = ArgumentCaptor.forClass(AdException.class);

        adViewManager.show();
        verify(mockAdViewListener, never()).viewReadyForImmediateDisplay(any(View.class));
        verify(mockAdViewListener).failedToLoad((AdException) exceptionCaptor.capture());
        assertEquals("SDK internal error: Creative has not been resolved yet", ((AdException) exceptionCaptor.getValue()).getMessage());
    }

    @Test
    public void whenInterstitialVideoNotResolved_Return()
    throws IllegalAccessException {
        AbstractCreative mockCreative = mock(AbstractCreative.class);
        when(mockCreative.isDisplay()).thenReturn(false);
        when(mockCreative.isVideo()).thenReturn(true);
        when(mockCreative.isResolved()).thenReturn(false);
        WhiteBox.field(AdViewManager.class, "currentCreative").set(adViewManager, mockCreative);

        TransactionManager mockTransactionManager = mock(TransactionManager.class);
        when(mockTransactionManager.getCurrentCreative()).thenReturn(mockCreative);
        WhiteBox.field(AdViewManager.class, "transactionManager").set(adViewManager, mockTransactionManager);

        ArgumentCaptor exceptionCaptor = ArgumentCaptor.forClass(AdException.class);

        adViewManager.show();
        verify(mockAdViewListener, never()).viewReadyForImmediateDisplay(any(View.class));
        verify(mockAdViewListener).failedToLoad((AdException) exceptionCaptor.capture());
        assertEquals("SDK internal error: Creative has not been resolved yet", ((AdException) exceptionCaptor.getValue()).getMessage());
    }

    @Test
    public void whenVideoNotResolved_Return() throws AdException, IllegalAccessException {
        VideoView mockVideoView = mock(VideoView.class);
        adViewManager = new AdViewManager(context, mockAdViewListener, mockVideoView, mock(InterstitialManager.class));

        AbstractCreative mockCreative = mock(AbstractCreative.class);
        when(mockCreative.isVideo()).thenReturn(true);
        when(mockCreative.isResolved()).thenReturn(false);
        WhiteBox.field(AdViewManager.class, "currentCreative").set(adViewManager, mockCreative);

        TransactionManager mockTransactionManager = mock(TransactionManager.class);
        when(mockTransactionManager.getCurrentCreative()).thenReturn(mockCreative);
        WhiteBox.field(AdViewManager.class, "transactionManager").set(adViewManager, mockTransactionManager);

        ArgumentCaptor exceptionCaptor = ArgumentCaptor.forClass(AdException.class);

        adViewManager.show();
        verify(mockAdViewListener, never()).viewReadyForImmediateDisplay(any(View.class));
        verify(mockAdViewListener).failedToLoad((AdException) exceptionCaptor.capture());
        assertEquals("SDK internal error: Creative has not been resolved yet", ((AdException) exceptionCaptor.getValue()).getMessage());
    }

    @Test
    public void creativeDidCompleteTest() throws Exception {

        VideoCreative mockVideoCreative = mock(VideoCreative.class);
        when(mockVideoCreative.getCreativeModel())
                .thenReturn(new VideoCreativeModel(mock(TrackingManager.class), mock(OmEventTracker.class), new AdUnitConfiguration()));
        when(mockVideoCreative.isVideo()).thenReturn(true);
        Transaction mockTransaction = mock(Transaction.class);
        ArrayList<CreativeFactory> creativeFactories = new ArrayList<>();
        TransactionManager mockTransactionManager = mock(TransactionManager.class);
        when(mockTransactionManager.getCurrentTransaction()).thenReturn(mockTransaction);
        when(mockTransaction.getCreativeFactories()).thenReturn(creativeFactories);

        WhiteBox.field(AdViewManager.class, "transactionManager").set(adViewManager, mockTransactionManager);
        WhiteBox.field(AdViewManager.class, "adView").set(adViewManager, mockAdView);

        adViewManager.creativeDidComplete(mockVideoCreative);
        verify(mockAdView).closeInterstitialVideo();
        verify(mockAdViewListener, times(1)).adCompleted();

        adViewManager.creativeDidComplete(mockVideoCreative);
        verify(mockAdViewListener, times(2)).adCompleted();
    }

    @Test
    public void creativeDidComplete_DaroFullscreen_NotifiesCompletionBeforeClosing() throws Exception {
        AdUnitConfiguration configuration = new AdUnitConfiguration();
        configuration.setDaroFullscreenRenderer(true);
        configuration.setRewarded(true);
        mockVideoCreativeWithConfiguration(configuration);
        TransactionManager transactions = mock(TransactionManager.class);
        when(transactions.getCurrentTransaction()).thenReturn(mock(Transaction.class));
        WhiteBox.field(AdViewManager.class, "transactionManager").set(adViewManager, transactions);
        WhiteBox.field(AdViewManager.class, "adConfiguration").set(adViewManager, configuration);
        WhiteBox.field(AdViewManager.class, "adView").set(adViewManager, mockAdView);

        adViewManager.creativeDidComplete(mockVideoCreative);

        org.mockito.InOrder order = inOrder(mockAdViewListener, mockAdView);
        order.verify(mockAdViewListener).adCompleted();
        order.verify(mockAdView).closeInterstitialVideo();
        verify(mockAdViewListener, times(1)).adCompleted();
    }

    @Test
    public void creativeDidComplete_DestroyedByCompletion_DoesNotShowEndCard() throws Exception {
        assertCompletionCallbackStopsOldCreative(true);
    }

    @Test
    public void creativeDidComplete_NewLoadFromCompletion_DoesNotShowOldEndCard() throws Exception {
        assertCompletionCallbackStopsOldCreative(false);
    }

    private void assertCompletionCallbackStopsOldCreative(boolean destroy) throws Exception {
        AdUnitConfiguration configuration = new AdUnitConfiguration();
        configuration.setDaroFullscreenRenderer(true);
        mockVideoCreativeWithConfiguration(configuration);
        TransactionManager transactions = mockTransactionWithEndCard();
        WhiteBox.field(AdViewManager.class, "transactionManager").set(adViewManager, transactions);
        WhiteBox.field(AdViewManager.class, "adConfiguration").set(adViewManager, configuration);
        WhiteBox.field(AdViewManager.class, "adView").set(adViewManager, mockAdView);
        doAnswer(invocation -> {
            if (destroy) {
                adViewManager.destroy();
            } else {
                adViewManager.loadVideoTransaction(configuration, "<VAST/>");
            }
            return null;
        }).when(mockAdViewListener).adCompleted();

        adViewManager.creativeDidComplete(mockVideoCreative);

        verify(mockAdView, never()).closeInterstitialVideo();
        verify(transactions, never()).incrementCreativesCounter();
        verify(mockInterstitialManager, never()).displayAdViewInInterstitial(any(), any(), any());
        verify(mockAdViewListener, never()).videoCreativePlaybackFinished();
    }

    @Test
    public void creativeDidComplete_InBannerStillFrame_DoesNotOpenCompanionFullscreen() throws Exception {
        AdUnitConfiguration configuration = new AdUnitConfiguration();
        mockVideoCreativeWithConfiguration(configuration);
        TransactionManager transactions = mockTransactionWithEndCard();
        VideoView banner = mock(VideoView.class);
        when(banner.isPrepareStillFrameEnabled()).thenReturn(true);
        WhiteBox.field(AdViewManager.class, "transactionManager").set(adViewManager, transactions);
        WhiteBox.field(AdViewManager.class, "adView").set(adViewManager, banner);

        adViewManager.creativeDidComplete(mockVideoCreative);

        verify(transactions, never()).incrementCreativesCounter();
        verify(mockInterstitialManager, never()).displayAdViewInInterstitial(any(), any());
        verify(mockInterstitialManager, never()).displayAdViewInInterstitial(any(), any(), any());
        verify(mockAdViewListener).videoCreativePlaybackFinished();
    }

    @Test
    public void creativeDidComplete_DaroRewardedWithEndCard_DoesNotAutoAdvanceOrReward() throws Exception {
        AdUnitConfiguration configuration = new AdUnitConfiguration();
        configuration.setDaroFullscreenRenderer(true);
        configuration.setRewarded(true);
        RewardManager rewardManager = new RewardManager();
        Runnable rewardListener = mock(Runnable.class);
        rewardManager.setRewardListener(rewardListener);
        configuration.setRewardManager(rewardManager);
        mockVideoCreativeWithConfiguration(configuration);

        TransactionManager mockTransactionManager = mockTransactionWithEndCard();
        WhiteBox.field(AdViewManager.class, "transactionManager").set(adViewManager, mockTransactionManager);
        WhiteBox.field(AdViewManager.class, "adConfiguration").set(adViewManager, configuration);
        WhiteBox.field(AdViewManager.class, "adView").set(adViewManager, mockAdView);

        adViewManager.creativeDidComplete(mockVideoCreative);

        verify(mockAdView, never()).closeInterstitialVideo();
        verify(mockTransactionManager, never()).incrementCreativesCounter();
        verify(mockInterstitialManager, never()).setInterstitialDisplayDelegate(any());
        verify(mockInterstitialManager, never()).displayAdViewInInterstitial(any(), any());
        verify(rewardListener, never()).run();
        assertFalse(rewardManager.getUserRewardedAlready());
        verify(mockAdViewListener).videoCreativePlaybackFinished();
        verify(mockAdViewListener).adCompleted();
    }

    @Test
    public void creativeDidComplete_DaroInterstitialWithEndCard_AdvancesAfterEndCardShown() throws Exception {
        AdUnitConfiguration configuration = new AdUnitConfiguration();
        configuration.setDaroFullscreenRenderer(true);
        configuration.setRewarded(false);
        mockVideoCreativeWithConfiguration(configuration);

        TransactionManager mockTransactionManager = mockTransactionWithEndCard();
        WhiteBox.field(AdViewManager.class, "transactionManager").set(adViewManager, mockTransactionManager);
        WhiteBox.field(AdViewManager.class, "adConfiguration").set(adViewManager, configuration);
        WhiteBox.field(AdViewManager.class, "adView").set(adViewManager, mockAdView);

        adViewManager.creativeDidComplete(mockVideoCreative);

        verify(mockAdView, never()).closeInterstitialVideo();
        verify(mockVideoCreative).destroy();
        verify(mockTransactionManager).incrementCreativesCounter();
        verify(mockInterstitialManager).setInterstitialDisplayDelegate(any());
        ArgumentCaptor<DialogEventListener> listenerCaptor = ArgumentCaptor.forClass(DialogEventListener.class);
        verify(mockInterstitialManager).displayAdViewInInterstitial(any(), eq(mockAdView), listenerCaptor.capture());
        verify(mockAdView, never()).hideInterstitialVideo();

        listenerCaptor.getValue().onEvent(DialogEventListener.EventType.SHOWN);

        verify(mockAdView).hideInterstitialVideo();
        verify(mockAdViewListener).videoCreativePlaybackFinished();
        verify(mockAdViewListener).adCompleted();
    }

    @Test
    public void videoInterstitialClose_DaroRewardedAfterReward_AdvancesToEndCard() throws Exception {
        AdViewManager.AdViewManagerInterstitialDelegate delegate = captureInterstitialDelegate();

        AdUnitConfiguration configuration = new AdUnitConfiguration();
        configuration.setDaroFullscreenRenderer(true);
        configuration.setRewarded(true);
        RewardManager rewardManager = new RewardManager();
        rewardManager.setUserRewardedAlready(true);
        configuration.setRewardManager(rewardManager);
        mockVideoCreativeWithConfiguration(configuration);

        TransactionManager mockTransactionManager = mockTransactionWithEndCard();
        WhiteBox.field(AdViewManager.class, "transactionManager").set(adViewManager, mockTransactionManager);
        WhiteBox.field(AdViewManager.class, "adConfiguration").set(adViewManager, configuration);
        WhiteBox.field(AdViewManager.class, "adView").set(adViewManager, mockAdView);
        clearInvocations(mockInterstitialManager);
        Runnable onEndCardShown = mock(Runnable.class);

        boolean handled = delegate.handleVideoInterstitialClose(onEndCardShown);

        assertTrue(handled);
        verify(mockVideoCreative).destroy();
        verify(mockTransactionManager).incrementCreativesCounter();
        verify(mockInterstitialManager).setInterstitialDisplayDelegate(any());
        ArgumentCaptor<DialogEventListener> listenerCaptor = ArgumentCaptor.forClass(DialogEventListener.class);
        verify(mockInterstitialManager).displayAdViewInInterstitial(any(), eq(mockAdView), listenerCaptor.capture());
        verify(onEndCardShown, never()).run();

        listenerCaptor.getValue().onEvent(DialogEventListener.EventType.MUTE);
        verify(onEndCardShown, never()).run();

        listenerCaptor.getValue().onEvent(DialogEventListener.EventType.SHOWN);
        verify(onEndCardShown).run();
    }

    @Test
    public void videoInterstitialClose_DaroRewardedBeforeReward_AdvancesToEndCardWithoutReward() throws Exception {
        AdViewManager.AdViewManagerInterstitialDelegate delegate = captureInterstitialDelegate();

        AdUnitConfiguration configuration = new AdUnitConfiguration();
        configuration.setDaroFullscreenRenderer(true);
        configuration.setRewarded(true);
        RewardManager rewardManager = new RewardManager();
        Runnable rewardListener = mock(Runnable.class);
        rewardManager.setRewardListener(rewardListener);
        configuration.setRewardManager(rewardManager);
        mockVideoCreativeWithConfiguration(configuration);

        TransactionManager mockTransactionManager = mockTransactionWithEndCard();
        WhiteBox.field(AdViewManager.class, "transactionManager").set(adViewManager, mockTransactionManager);
        WhiteBox.field(AdViewManager.class, "adConfiguration").set(adViewManager, configuration);
        WhiteBox.field(AdViewManager.class, "adView").set(adViewManager, mockAdView);
        clearInvocations(mockInterstitialManager);
        Runnable onEndCardShown = mock(Runnable.class);

        boolean handled = delegate.handleVideoInterstitialClose(onEndCardShown);

        assertTrue(handled);
        verify(mockVideoCreative).destroy();
        verify(mockTransactionManager).incrementCreativesCounter();
        verify(mockInterstitialManager).setInterstitialDisplayDelegate(any());
        ArgumentCaptor<DialogEventListener> listenerCaptor = ArgumentCaptor.forClass(DialogEventListener.class);
        verify(mockInterstitialManager).displayAdViewInInterstitial(any(), eq(mockAdView), listenerCaptor.capture());
        listenerCaptor.getValue().onEvent(DialogEventListener.EventType.SHOWN);
        verify(onEndCardShown).run();
        verify(rewardListener, never()).run();
        assertFalse(rewardManager.getUserRewardedAlready());
    }

    @Test
    public void friendlyObstruction_RegistersWithDisplayedEndCardNotTheDestroyedVideo() throws Exception {
        AdViewManager.AdViewManagerInterstitialDelegate delegate = captureInterstitialDelegate();
        AdUnitConfiguration configuration = new AdUnitConfiguration();
        configuration.setDaroFullscreenRenderer(true);
        configuration.setRewarded(true);
        mockVideoCreativeWithConfiguration(configuration);
        TransactionManager transactions = mockTransactionWithEndCard();
        WhiteBox.field(AdViewManager.class, "transactionManager").set(adViewManager, transactions);
        WhiteBox.field(AdViewManager.class, "adConfiguration").set(adViewManager, configuration);
        WhiteBox.field(AdViewManager.class, "adView").set(adViewManager, mockAdView);
        WhiteBox.field(AdViewManager.class, "currentCreative").set(adViewManager, mockVideoCreative);
        HTMLCreative endCard = (HTMLCreative) transactions.getCurrentTransaction()
                .getCreativeFactories().get(1).getCreative();
        android.view.View videoButton = new android.view.View(context);
        android.view.View endCardButton = new android.view.View(context);

        delegate.addFriendlyObstruction(videoButton, "AdChoices");
        assertTrue(delegate.handleVideoInterstitialClose(mock(Runnable.class)));
        delegate.addFriendlyObstruction(endCardButton, "AdChoices");

        ArgumentCaptor<InternalFriendlyObstruction> videoCaptor = ArgumentCaptor.forClass(InternalFriendlyObstruction.class);
        verify(mockVideoCreative).addOmFriendlyObstruction(videoCaptor.capture());
        assertSame(videoButton, videoCaptor.getValue().getView());
        ArgumentCaptor<InternalFriendlyObstruction> endCardCaptor = ArgumentCaptor.forClass(InternalFriendlyObstruction.class);
        verify(endCard).addOmFriendlyObstruction(endCardCaptor.capture());
        assertSame(endCardButton, endCardCaptor.getValue().getView());
        assertEquals("AdChoices", endCardCaptor.getValue().getDetailedDescription());
    }

    @Test
    public void videoInterstitialSkip_DaroRewardedWithEndCard_CompletesOnceWithoutReward() throws Exception {
        assertDaroSkipLifecycle(true, true);
    }

    @Test
    public void videoInterstitialSkip_DaroRewardedWithoutEndCard_CompletesOnceWithoutReward() throws Exception {
        assertDaroSkipLifecycle(true, false);
    }

    @Test
    public void videoInterstitialSkip_DaroInterstitialWithEndCard_CompletesOnce() throws Exception {
        assertDaroSkipLifecycle(false, true);
    }

    @Test
    public void videoInterstitialSkip_DaroInterstitialWithoutEndCard_CompletesOnce() throws Exception {
        assertDaroSkipLifecycle(false, false);
    }

    @Test
    public void daroCompanionWindowFailureDisposesWindowsAndClosesInsteadOfLeavingBlankActivity() throws Exception {
        AdViewManager.AdViewManagerInterstitialDelegate delegate = captureInterstitialDelegate();
        AdUnitConfiguration configuration = new AdUnitConfiguration();
        configuration.setDaroFullscreenRenderer(true);
        mockVideoCreativeWithConfiguration(configuration);
        TransactionManager transactions = mockTransactionWithEndCard();
        WhiteBox.field(AdViewManager.class, "transactionManager").set(adViewManager, transactions);
        WhiteBox.field(AdViewManager.class, "adConfiguration").set(adViewManager, configuration);
        WhiteBox.field(AdViewManager.class, "adView").set(adViewManager, mockAdView);
        doThrow(new android.view.WindowManager.BadTokenException("dead window"))
            .when(mockInterstitialManager).displayAdViewInInterstitial(any(), eq(mockAdView), any());
        Runnable shown = mock(Runnable.class);
        assertTrue(delegate.handleVideoInterstitialClose(shown));
        verify(mockAdView).dismissInterstitialAfterFailure();
        verify(mockInterstitialManager).interstitialAdClosed();
        verify(shown, never()).run();
        verify(mockAdViewListener, never()).adCompleted();
    }

    @Test
    public void videoInterstitialClose_DaroInterstitial_AdvancesToEndCardAfterShown() throws Exception {
        AdViewManager.AdViewManagerInterstitialDelegate delegate = captureInterstitialDelegate();

        AdUnitConfiguration configuration = new AdUnitConfiguration();
        configuration.setDaroFullscreenRenderer(true);
        configuration.setRewarded(false);
        mockVideoCreativeWithConfiguration(configuration);

        TransactionManager mockTransactionManager = mockTransactionWithEndCard();
        WhiteBox.field(AdViewManager.class, "transactionManager").set(adViewManager, mockTransactionManager);
        WhiteBox.field(AdViewManager.class, "adConfiguration").set(adViewManager, configuration);
        WhiteBox.field(AdViewManager.class, "adView").set(adViewManager, mockAdView);
        clearInvocations(mockInterstitialManager);
        Runnable onEndCardShown = mock(Runnable.class);

        boolean handled = delegate.handleVideoInterstitialClose(onEndCardShown);

        assertTrue(handled);
        verify(mockVideoCreative).destroy();
        verify(mockTransactionManager).incrementCreativesCounter();
        verify(mockInterstitialManager).setInterstitialDisplayDelegate(any());
        ArgumentCaptor<DialogEventListener> listenerCaptor = ArgumentCaptor.forClass(DialogEventListener.class);
        verify(mockInterstitialManager).displayAdViewInInterstitial(any(), eq(mockAdView), listenerCaptor.capture());
        verify(onEndCardShown, never()).run();

        listenerCaptor.getValue().onEvent(DialogEventListener.EventType.SHOWN);

        verify(onEndCardShown).run();
    }

    @Test
    public void creativeDidComplete_NonDaroRewardedWithEndCard_AutoAdvancesToEndCard() throws Exception {
        AdUnitConfiguration configuration = new AdUnitConfiguration();
        configuration.setRewarded(true);
        mockVideoCreativeWithConfiguration(configuration);

        TransactionManager mockTransactionManager = mockTransactionWithEndCard();
        WhiteBox.field(AdViewManager.class, "transactionManager").set(adViewManager, mockTransactionManager);
        WhiteBox.field(AdViewManager.class, "adConfiguration").set(adViewManager, configuration);
        WhiteBox.field(AdViewManager.class, "adView").set(adViewManager, mockAdView);

        adViewManager.creativeDidComplete(mockVideoCreative);

        verify(mockAdView).closeInterstitialVideo();
        verify(mockTransactionManager).incrementCreativesCounter();
        verify(mockInterstitialManager).setInterstitialDisplayDelegate(any());
        verify(mockInterstitialManager).displayAdViewInInterstitial(any(), eq(mockAdView));
        verify(mockAdViewListener).videoCreativePlaybackFinished();
    }

    @Test
    public void creativeWasClickedTest() {
        AbstractCreative mockCreative = mock(AbstractCreative.class);

        adViewManager.creativeWasClicked(mockCreative, "test");
        verify(mockAdViewListener).creativeClicked(eq("test"));
    }

    @Test
    public void creativeInterstitialDidCloseTest() throws IllegalAccessException {
        AbstractCreative mockCreative = mock(AbstractCreative.class);
        TransactionManager mock = mock(TransactionManager.class);
        Transaction transaction = mock(Transaction.class);
        when(mock.getCurrentTransaction()).thenReturn(transaction);
        WhiteBox.field(AdViewManager.class, "transactionManager").set(adViewManager, mock);

        adViewManager.creativeInterstitialDidClose(mockCreative);
        verify(mockAdViewListener).creativeInterstitialClosed();
    }

    @Test
    public void creativeDidExpandTest() {
        AbstractCreative mockCreative = mock(AbstractCreative.class);

        adViewManager.creativeDidExpand(mockCreative);
        verify(mockAdViewListener).creativeExpanded();
    }

    @Test
    public void creativeDidCollapseTest() {
        AbstractCreative mockCreative = mock(AbstractCreative.class);

        adViewManager.creativeDidCollapse(mockCreative);
        verify(mockAdViewListener).creativeCollapsed();
    }

    @Test
    public void creativeVolumeStateChanged_NotifyListener() {
        adViewManager.creativeMuted(mockVideoCreative);
        verify(mockAdViewListener).creativeMuted();

        adViewManager.creativeUnMuted(mockVideoCreative);
        verify(mockAdViewListener).creativeMuted();
    }

    @Test
    public void creativePlaybackStateChanged_NotifyListener() {
        adViewManager.creativePaused(mockVideoCreative);
        verify(mockAdViewListener).creativePaused();

        adViewManager.creativeResumed(mockVideoCreative);
        verify(mockAdViewListener).creativeResumed();
    }

    @Test
    public void changeVolumeState_InvokeCreative() throws IllegalAccessException {
        setupCreative();

        adViewManager.mute();
        verify(mockVideoCreative).mute();

        adViewManager.unmute();
        verify(mockVideoCreative).unmute();
    }

    @Test
    public void trackVideoEvent_TrackOnCreative() throws IllegalAccessException {
        setupCreative();

        adViewManager.trackVideoEvent(VideoAdEvent.Event.AD_MUTE);

        verify(mockVideoCreative).trackVideoEvent(VideoAdEvent.Event.AD_MUTE);
    }

    @Test
    public void trackVideoEventWithoutCreative_NoException() {
        adViewManager.trackVideoEvent(VideoAdEvent.Event.AD_MUTE);

        verify(mockVideoCreative, never()).trackVideoEvent(any());
    }

    @Test
    public void isNotShowingEndCard_withEndCard_ReturnFalse() throws IllegalAccessException {
        setupCreative();
        when(mockVideoCreative.isDisplay()).thenReturn(true);
        when(mockVideoCreative.isEndCard()).thenReturn(true);

        assertFalse(adViewManager.isNotShowingEndCard());
    }

    @Test
    public void isNotShowingEndCard_noEndCard_ReturnTrue() throws IllegalAccessException {
        setupCreative();
        when(mockVideoCreative.isDisplay()).thenReturn(false);
        when(mockVideoCreative.isEndCard()).thenReturn(true);

        assertTrue(adViewManager.isNotShowingEndCard());
    }

    @Test
    public void hasEndCard_withEndCard_ReturnTrue() throws IllegalAccessException {
        setupCreative();
        when(mockVideoCreative.isDisplay()).thenReturn(true);

        assertTrue(adViewManager.hasEndCard());
    }

    @Test
    public void hasEndCard_noEndCard_ReturnFalse() throws IllegalAccessException {
        setupCreative();
        when(mockVideoCreative.isDisplay()).thenReturn(false);
        when(mockVideoCreative.isEndCard()).thenReturn(true);

        assertFalse(adViewManager.hasEndCard());
    }

    @Test
    public void hideTest() throws IllegalAccessException {
        AbstractCreative mockCreative = mock(AbstractCreative.class);

        adViewManager.hide();
        verify(mockAdView, never()).removeView(any(View.class));
        WhiteBox.field(AdViewManager.class, "currentCreative").set(adViewManager, mockCreative);
        adViewManager.hide();
        verify(mockAdView).removeView(any());
    }

    @Test
    public void destroy_Cleanup() throws IllegalAccessException {
        setupCreative();
        TransactionManager mockTransactionManager = mock(TransactionManager.class);
        WhiteBox.field(AdViewManager.class, "transactionManager").set(adViewManager, mockTransactionManager);

        adViewManager.destroy();
        verify(mockTransactionManager).destroy();
        verify(mockVideoCreative).destroy();
    }

    @Test
    public void setAdVisibilityTest() throws IllegalAccessException {
        AbstractCreative mockCreative = mock(AbstractCreative.class);
        WhiteBox.field(AdViewManager.class, "currentCreative").set(adViewManager, mockCreative);

        adViewManager.setAdVisibility(View.INVISIBLE);
        verify(mockCreative).handleAdWindowNoFocus();

        adViewManager.setAdVisibility(View.VISIBLE);
        verify(mockCreative).handleAdWindowFocus();
    }

    @Test
    public void testGetMediaDuration() throws IllegalAccessException {
        long mediaDuration = adViewManager.getMediaDuration();
        assertEquals(0, mediaDuration);
        VideoCreative videoCreative = mock(VideoCreative.class);
        long expectedValue = 15 * 1000;
        when(videoCreative.getMediaDuration()).thenReturn(expectedValue);
        WhiteBox.field(AdViewManager.class, "currentCreative").set(adViewManager, videoCreative);
        assertEquals(expectedValue, adViewManager.getMediaDuration());
    }

    @Test
    public void testInterstitialClosed() throws IllegalAccessException {
        assertFalse(adViewManager.isInterstitialClosed());

        VideoCreative videoCreative = mock(VideoCreative.class);
        final VideoCreativeModel videoCreativeModel = mock(VideoCreativeModel.class);

        when(videoCreative.getCreativeModel()).thenReturn(videoCreativeModel);
        when(videoCreative.isInterstitialClosed()).thenReturn(true);
        WhiteBox.field(AdViewManager.class, "currentCreative").set(adViewManager, videoCreative);
        assertTrue(adViewManager.isInterstitialClosed());
        when(videoCreativeModel.hasEndCard()).thenReturn(false);
        WhiteBox.field(VideoCreative.class, "model").set(videoCreative, videoCreativeModel);
        when(videoCreative.isInterstitialClosed()).then(new Answer<Object>() {
            @Override
            public Object answer(InvocationOnMock invocation) throws Throwable {
                videoCreativeModel.trackVideoEvent(VideoAdEvent.Event.AD_CLOSE);
                return null;
            }
        });
        adViewManager.isInterstitialClosed();
        verify(videoCreativeModel).trackVideoEvent(VideoAdEvent.Event.AD_CLOSE);
    }

    @Test
    public void testIsPlaying() throws IllegalAccessException {
        assertFalse(adViewManager.isPlaying());

        setupCreative();

        assertTrue(adViewManager.isPlaying());
    }

    private void setupCreative() throws IllegalAccessException {
        when(mockVideoCreative.isBuiltInVideo()).thenReturn(true);
        when(mockVideoCreative.isPlaying()).thenReturn(true);
        when(mockVideoCreative.getCreativeView()).thenReturn(mockVideoCreativeView);
        WhiteBox.field(AdViewManager.class, "currentCreative").set(adViewManager, mockVideoCreative);
    }

    @Test
    public void testReturnFromVideo() throws IllegalAccessException {
        View mockCallView = mock(View.class);

        setupCreative();

        when(mockVideoCreative.isVideo()).thenReturn(true);
        adViewManager.returnFromVideo(mockCallView);
        verify(mockVideoCreativeView).hideCallToAction();
        verify(mockVideoCreative).updateAdView(mockCallView);
        verify(mockVideoCreativeView).mute();
        verify(mockVideoCreative).onPlayerStateChanged(InternalPlayerState.NORMAL);
    }

    @Test
    public void loadCreativeModels_routesResultIntoSameTransactionPath_withoutBidOrVideoFetch()
    throws IllegalAccessException {
        TransactionManager mockTransactionManager = mock(TransactionManager.class);
        WhiteBox.field(AdViewManager.class, "transactionManager").set(adViewManager, mockTransactionManager);
        AdUnitConfiguration config = new AdUnitConfiguration();
        CreativeModelsMaker.Result result = new CreativeModelsMaker.Result();

        adViewManager.loadCreativeModels(config, result);

        verify(mockTransactionManager).resetState();
        verify(mockTransactionManager).onCreativeModelReady(result);
        verify(mockTransactionManager, never()).fetchBidTransaction(any(AdUnitConfiguration.class), any());
        verify(mockTransactionManager, never()).fetchVideoTransaction(any(AdUnitConfiguration.class), anyString());
        assertSame(config, adViewManager.getAdConfiguration());
    }

    @Test
    public void loadCreativeModels_withNullResult_failsGracefullyWithoutNpe()
    throws IllegalAccessException {
        TransactionManager mockTransactionManager = mock(TransactionManager.class);
        WhiteBox.field(AdViewManager.class, "transactionManager").set(adViewManager, mockTransactionManager);
        AdUnitConfiguration config = new AdUnitConfiguration();

        adViewManager.loadCreativeModels(config, null);

        ArgumentCaptor exceptionCaptor = ArgumentCaptor.forClass(AdException.class);
        verify(mockTransactionManager).resetState();
        verify(mockTransactionManager, never()).onCreativeModelReady(any());
        verify(mockAdViewListener).failedToLoad((AdException) exceptionCaptor.capture());
        assertSame(config, adViewManager.getAdConfiguration());
        assertEquals(
                "SDK internal error: loadCreativeModels - Result is null",
                ((AdException) exceptionCaptor.getValue()).getMessage()
        );
    }

    @Test
    public void testCanShowFullScreen() throws IllegalAccessException {
        assertFalse(adViewManager.canShowFullScreen());
        setupCreative();
        assertTrue(adViewManager.canShowFullScreen());
    }

    @Test
    public void testTrackVideoStateChange() throws IllegalAccessException {
        WhiteBox.field(AdViewManager.class, "currentCreative").set(adViewManager, mockVideoCreative);
        when(mockVideoCreative.isVideo()).thenReturn(true);

        adViewManager.trackVideoStateChange(InternalPlayerState.NORMAL);

        verify(mockVideoCreative).trackVideoStateChange(eq(InternalPlayerState.NORMAL));
    }

    @Test
    public void testUpdateAdView() throws IllegalAccessException {
        setupCreative();
        View mock = mock(View.class);
        adViewManager.updateAdView(mock);
        verify(mockVideoCreative).updateAdView(mock);
    }

    @Test
    public void whenConditionNotMet_ResumeNotCalled() {
        adViewManager.resume();
        verify(mockVideoCreative, never()).resume();
    }

    @Test
    public void whenConditionNotMet_PauseNotCalled() {
        adViewManager.pause();
        verify(mockVideoCreative, never()).pause();
    }

    @Test
    public void whenResumeCalled_CreativeResumeCalled() throws IllegalAccessException {
        WhiteBox.field(AdViewManager.class, "currentCreative").set(adViewManager, mockVideoCreative);
        when(mockVideoCreative.isVideo()).thenReturn(true);
        adViewManager.resume();
        verify(mockVideoCreative).resume();
    }

    @Test
    public void whenResumeCalled_CreativePauseCalled() throws IllegalAccessException {
        WhiteBox.field(AdViewManager.class, "currentCreative").set(adViewManager, mockVideoCreative);
        when(mockVideoCreative.isVideo()).thenReturn(true);
        adViewManager.pause();
        verify(mockVideoCreative).pause();
    }

    @Test
    public void whenFetchedWithException_callFailedToLoad() {
        AdException adException = new AdException(AdException.INTERNAL_ERROR, "Error message");
        adViewManager.onFetchingFailed(adException);

        ArgumentCaptor exceptionCaptor = ArgumentCaptor.forClass(AdException.class);
        verify(mockAdViewListener).failedToLoad((AdException) exceptionCaptor.capture());
        assertEquals("SDK internal error: Error message", ((AdException) exceptionCaptor.getValue()).getMessage());
    }

    @Test
    public void inBannerLoadDoesNotStartVideoBeforeFirstFrameCallback() throws Exception {
        AdUnitConfiguration configuration = new AdUnitConfiguration();
        configuration.setBuiltInVideo(true);
        mockVideoCreativeWithConfiguration(configuration);
        when(mockVideoCreative.isResolved()).thenReturn(true);
        when(mockVideoCreative.getCreativeView()).thenReturn(mockVideoCreativeView);
        TransactionManager transactions = mockTransactionWithoutEndCard();
        VideoView banner = mock(VideoView.class);
        when(banner.isPrepareStillFrameEnabled()).thenReturn(true);
        WhiteBox.field(AdViewManager.class, "transactionManager").set(adViewManager, transactions);
        WhiteBox.field(AdViewManager.class, "adView").set(adViewManager, banner);
        WhiteBox.field(AdViewManager.class, "adConfiguration").set(adViewManager, configuration);

        adViewManager.onFetchingCompleted(transactions.getCurrentTransaction());

        verify(mockAdViewListener).adLoaded(any(AdDetails.class));
        verify(mockVideoCreative, never()).display();
        adViewManager.show();
        verify(mockVideoCreative).display();
    }

    @Test
    public void whenFetchedSuccessful_ProcessTransaction() {
        Transaction mockTransaction = mock(Transaction.class);
        CreativeFactory mockFactory = mock(CreativeFactory.class);
        AbstractCreative mockCreative = mock(AbstractCreative.class);
        when(mockFactory.getCreative()).thenReturn(mockCreative);
        List<CreativeFactory> creativeFactories = new ArrayList<>();
        creativeFactories.add(mockFactory);

        when(mockTransaction.getTransactionState()).thenReturn("state");
        when(mockTransaction.getCreativeFactories()).thenReturn(creativeFactories);

        adViewManager.onFetchingCompleted(mockTransaction);
        verify(mockCreative).createOmAdSession();
        verify(mockAdViewListener).adLoaded(any(AdDetails.class));
    }

    @Test
    public void persistentObstruction_IsAppliedRightAfterEachNewSessionIsCreated() {
        View button = new View(context);
        adViewManager.setDaroPersistentObstruction(button, "AdChoices");
        AbstractCreative first = mock(AbstractCreative.class);
        AbstractCreative second = mock(AbstractCreative.class);

        adViewManager.onFetchingCompleted(transactionOf(first));
        adViewManager.onFetchingCompleted(transactionOf(second));

        for (AbstractCreative creative : new AbstractCreative[]{first, second}) {
            InOrder order = inOrder(creative);
            order.verify(creative).createOmAdSession();
            ArgumentCaptor<InternalFriendlyObstruction> captor = ArgumentCaptor.forClass(InternalFriendlyObstruction.class);
            order.verify(creative).addOmFriendlyObstruction(captor.capture());
            assertSame(button, captor.getValue().getView());
            assertEquals("AdChoices", captor.getValue().getDetailedDescription());
            assertEquals(InternalFriendlyObstruction.Purpose.OTHER, captor.getValue().getPurpose());
        }
    }

    @Test
    public void persistentObstruction_SetAfterSessionStartedReachesTheLiveSessionOncePerView() {
        AbstractCreative creative = mock(AbstractCreative.class);
        adViewManager.onFetchingCompleted(transactionOf(creative));
        verify(creative, never()).addOmFriendlyObstruction(any());
        View button = new View(context);
        View other = new View(context);

        adViewManager.setDaroPersistentObstruction(button, "AdChoices");
        adViewManager.setDaroPersistentObstruction(button, "AdChoices");
        verify(creative, times(1)).addOmFriendlyObstruction(any());

        adViewManager.setDaroPersistentObstruction(other, "AdChoices");
        ArgumentCaptor<InternalFriendlyObstruction> captor = ArgumentCaptor.forClass(InternalFriendlyObstruction.class);
        verify(creative, times(2)).addOmFriendlyObstruction(captor.capture());
        assertSame(button, captor.getAllValues().get(0).getView());
        assertSame(other, captor.getAllValues().get(1).getView());
    }

    @Test
    public void persistentObstruction_IsNotAppliedToStaleOrDestroyedSessionsOrAfterClearing() {
        View button = new View(context);
        AbstractCreative stale = mock(AbstractCreative.class);
        adViewManager.onFetchingCompleted(transactionOf(stale));
        adViewManager.resetTransactionState();
        adViewManager.setDaroPersistentObstruction(button, "AdChoices");
        verify(stale, never()).addOmFriendlyObstruction(any());

        adViewManager.setDaroPersistentObstruction(null, null);
        AbstractCreative cleared = mock(AbstractCreative.class);
        adViewManager.onFetchingCompleted(transactionOf(cleared));
        verify(cleared, never()).addOmFriendlyObstruction(any());

        adViewManager.setDaroPersistentObstruction(button, "AdChoices");
        verify(cleared).addOmFriendlyObstruction(any());
        adViewManager.destroy();
        adViewManager.setDaroPersistentObstruction(new View(context), "AdChoices");
        verify(cleared, times(1)).addOmFriendlyObstruction(any());
    }

    private Transaction transactionOf(AbstractCreative creative) {
        Transaction transaction = mock(Transaction.class);
        CreativeFactory factory = mock(CreativeFactory.class);
        when(factory.getCreative()).thenReturn(creative);
        List<CreativeFactory> factories = new ArrayList<>();
        factories.add(factory);
        when(transaction.getTransactionState()).thenReturn("state");
        when(transaction.getCreativeFactories()).thenReturn(factories);
        return transaction;
    }

    private void mockVideoCreativeWithConfiguration(AdUnitConfiguration configuration) {
        VideoCreativeModel videoModel = new VideoCreativeModel(
                mock(TrackingManager.class),
                mock(OmEventTracker.class),
                configuration
        );
        when(mockVideoCreative.getCreativeModel()).thenReturn(videoModel);
        when(mockVideoCreative.isVideo()).thenReturn(true);
        when(mockVideoCreative.isBuiltInVideo()).thenReturn(false);
    }

    private AdViewManager.AdViewManagerInterstitialDelegate captureInterstitialDelegate() {
        ArgumentCaptor<AdViewManager.AdViewManagerInterstitialDelegate> delegateCaptor =
                ArgumentCaptor.forClass(AdViewManager.AdViewManagerInterstitialDelegate.class);
        verify(mockInterstitialManager).setAdViewManagerInterstitialDelegate(delegateCaptor.capture());
        return delegateCaptor.getValue();
    }

    private TransactionManager mockTransactionWithEndCard() {
        Transaction mockTransaction = mock(Transaction.class);
        CreativeFactory mockVideoFactory = mock(CreativeFactory.class);
        CreativeFactory mockEndCardFactory = mock(CreativeFactory.class);
        HTMLCreative mockEndCardCreative = mock(HTMLCreative.class);

        when(mockVideoFactory.getCreative()).thenReturn(mockVideoCreative);
        when(mockEndCardFactory.getCreative()).thenReturn(mockEndCardCreative);

        List<CreativeFactory> creativeFactories = new ArrayList<>();
        creativeFactories.add(mockVideoFactory);
        creativeFactories.add(mockEndCardFactory);
        when(mockTransaction.getCreativeFactories()).thenReturn(creativeFactories);

        TransactionManager mockTransactionManager = mock(TransactionManager.class);
        when(mockTransactionManager.getCurrentTransaction()).thenReturn(mockTransaction);
        when(mockTransactionManager.getCurrentCreative()).thenReturn(mockVideoCreative);
        when(mockTransactionManager.hasNextCreative()).thenReturn(true);
        return mockTransactionManager;
    }

    private TransactionManager mockTransactionWithoutEndCard() {
        Transaction mockTransaction = mock(Transaction.class);
        CreativeFactory mockVideoFactory = mock(CreativeFactory.class);
        when(mockVideoFactory.getCreative()).thenReturn(mockVideoCreative);
        List<CreativeFactory> creativeFactories = new ArrayList<>();
        creativeFactories.add(mockVideoFactory);
        when(mockTransaction.getCreativeFactories()).thenReturn(creativeFactories);

        TransactionManager mockTransactionManager = mock(TransactionManager.class);
        when(mockTransactionManager.getCurrentTransaction()).thenReturn(mockTransaction);
        when(mockTransactionManager.getCurrentCreative()).thenReturn(mockVideoCreative);
        when(mockTransactionManager.hasNextCreative()).thenReturn(false);
        return mockTransactionManager;
    }

    private void assertDaroSkipLifecycle(boolean rewarded, boolean hasEndCard) throws Exception {
        AdViewManager.AdViewManagerInterstitialDelegate delegate = captureInterstitialDelegate();
        AdUnitConfiguration configuration = new AdUnitConfiguration();
        configuration.setDaroFullscreenRenderer(true);
        configuration.setRewarded(rewarded);
        RewardManager rewardManager = new RewardManager();
        Runnable rewardListener = mock(Runnable.class);
        rewardManager.setRewardListener(rewardListener);
        configuration.setRewardManager(rewardManager);
        mockVideoCreativeWithConfiguration(configuration);

        TransactionManager transactionManager = hasEndCard
                ? mockTransactionWithEndCard()
                : mockTransactionWithoutEndCard();
        WhiteBox.field(AdViewManager.class, "transactionManager").set(adViewManager, transactionManager);
        WhiteBox.field(AdViewManager.class, "adConfiguration").set(adViewManager, configuration);
        WhiteBox.field(AdViewManager.class, "adView").set(adViewManager, mockAdView);
        clearInvocations(mockInterstitialManager);
        when(mockVideoCreative.wasSkipped()).thenReturn(true);
        doAnswer(invocation -> {
            adViewManager.creativeDidComplete(mockVideoCreative);
            return null;
        }).when(mockVideoCreative).skip();

        boolean handled = delegate.handleVideoInterstitialSkip(mock(Runnable.class));

        assertTrue(handled);
        verify(mockVideoCreative, times(1)).skip();
        verify(mockAdViewListener, never()).adCompleted();
        verify(mockAdViewListener, times(1)).videoCreativePlaybackFinished();
        verify(rewardListener, never()).run();
        assertFalse(rewardManager.getUserRewardedAlready());
        if (hasEndCard) {
            verify(transactionManager, times(1)).incrementCreativesCounter();
            verify(mockVideoCreative, times(1)).destroy();
            verify(mockAdView, never()).closeInterstitialVideo();
            verify(mockInterstitialManager, times(1)).setInterstitialDisplayDelegate(any());
        } else {
            verify(transactionManager, never()).incrementCreativesCounter();
            verify(mockAdView, times(1)).closeInterstitialVideo();
            verify(mockInterstitialManager, never()).setInterstitialDisplayDelegate(any());
        }
    }
}
