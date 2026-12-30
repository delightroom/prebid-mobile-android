package org.prebid.mobile.rendering.models;

import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import android.app.Activity;
import android.content.Context;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.prebid.mobile.api.data.AdFormat;
import org.prebid.mobile.api.exceptions.AdException;
import org.prebid.mobile.configuration.AdUnitConfiguration;
import org.prebid.mobile.rendering.loading.AdLoadListener;
import org.prebid.mobile.rendering.loading.CreativeFactory;
import org.prebid.mobile.rendering.models.internal.VisibilityTrackerResult;
import org.prebid.mobile.rendering.models.ntv.NativeEventTracker;
import org.prebid.mobile.rendering.networking.tracking.TrackingManager;
import org.prebid.mobile.rendering.parser.AdResponseParserVast;
import org.prebid.mobile.rendering.sdk.ManagersResolver;
import org.prebid.mobile.rendering.session.manager.OmAdSessionManager;
import org.prebid.mobile.rendering.utils.exposure.ViewExposure;
import org.prebid.mobile.rendering.video.OmEventTracker;
import org.prebid.mobile.rendering.views.interstitial.InterstitialManager;
import org.prebid.mobile.rendering.views.webview.PrebidWebViewInterstitial;
import org.prebid.mobile.rendering.views.webview.WebViewBase;
import org.prebid.mobile.test.utils.WhiteBox;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;

/**
 * Drives a VAST companion the way the fullscreen renderer does:
 * CreativeModelsMakerVast -> CreativeFactory -> HTMLCreative -> first visible event.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class EndCardCreativeViewTrackingTest {

    private static final String CREATIVE_VIEW = "https://tracker.example/companion-creative-view";
    private static final String STATIC_RESOURCE =
            "<StaticResource creativeType='image/png'>https://cdn.example/end-card.png</StaticResource>";
    private static final String HTML_RESOURCE = "<HTMLResource><![CDATA[<div>end card</div>]]></HTMLResource>";
    private static final String CREATIVE_VIEW_TRACKING =
            "<TrackingEvents><Tracking event='creativeView'>" + CREATIVE_VIEW + "</Tracking></TrackingEvents>";

    private Context context;
    private TrackingManager trackingManager;
    private CreativeFactory.Listener factoryListener;

    @Before
    public void setUp() throws Exception {
        context = Robolectric.buildActivity(Activity.class).create().get();
        ManagersResolver.getInstance().prepare(context);

        trackingManager = mock(TrackingManager.class);
        WhiteBox.field(TrackingManager.class, "sInstance").set(null, trackingManager);

        PrebidWebViewInterstitial webView = mock(PrebidWebViewInterstitial.class);
        when(webView.getWebView()).thenReturn(mock(WebViewBase.class));
        ViewPool viewPool = mock(ViewPool.class);
        when(viewPool.getUnoccupiedView(any(), any(), any(), any())).thenReturn(webView);
        WhiteBox.field(ViewPool.class, "sInstance").set(null, viewPool);

        factoryListener = mock(CreativeFactory.Listener.class);
    }

    @After
    public void tearDown() throws Exception {
        WhiteBox.field(TrackingManager.class, "sInstance").set(null, null);
        WhiteBox.field(ViewPool.class, "sInstance").set(null, null);
    }

    @Test
    public void rewardedStaticEndCard_firesCreativeViewOnceWhenVisible() throws Exception {
        assertCreativeViewFiresOnce(endCardModel(STATIC_RESOURCE + CREATIVE_VIEW_TRACKING, true));
    }

    @Test
    public void interstitialHtmlEndCard_firesCreativeViewOnceWhenVisible() throws Exception {
        assertCreativeViewFiresOnce(endCardModel(HTML_RESOURCE + CREATIVE_VIEW_TRACKING, false));
    }

    @Test
    public void endCardWithoutCreativeView_firesNothing() throws Exception {
        HTMLCreative creative = createCreative(endCardModel(STATIC_RESOURCE, true));

        creative.onVisibilityEvent(visibility(true, true));

        verifyNoMoreInteractions(trackingManager);
    }

    @Test
    public void htmlInterstitial_firesViewableAndImpressionUrlsOnceWhenVisible() throws Exception {
        CreativeModel model = htmlModel();
        model.setViewableUrl("https://tracker.example/viewable");
        model.setImpressionUrl("https://tracker.example/impression");
        HTMLCreative creative = createCreative(model);

        creative.onVisibilityEvent(visibility(true, true));
        creative.onVisibilityEvent(visibility(true, false));

        verify(trackingManager, times(1)).fireEventTrackingImpressionURLs(
                urls("https://tracker.example/viewable", "https://tracker.example/impression"));
        verifyNoMoreInteractions(trackingManager);
    }

    @Test
    public void htmlInterstitialWithoutTrackingUrls_failsToLoad() throws Exception {
        createCreative(htmlModel());

        ArgumentCaptor<AdException> error = ArgumentCaptor.forClass(AdException.class);
        verify(factoryListener).onFailure(error.capture());
        assertTrue(error.getValue().getMessage().contains("Tracking info not found"));
    }

    private void assertCreativeViewFiresOnce(CreativeModel model) throws Exception {
        HTMLCreative creative = createCreative(model);

        creative.onVisibilityEvent(visibility(false, false));
        verify(trackingManager, never()).fireEventTrackingImpressionURLs(any());

        creative.onVisibilityEvent(visibility(true, true));
        creative.onVisibilityEvent(visibility(true, false));

        verify(trackingManager, times(1)).fireEventTrackingImpressionURLs(urls(CREATIVE_VIEW));
        verifyNoMoreInteractions(trackingManager);
    }

    private CreativeModel endCardModel(String companionContent, boolean rewarded) throws Exception {
        AdUnitConfiguration configuration = new AdUnitConfiguration();
        configuration.setAdFormat(AdFormat.VAST);
        configuration.setRewarded(rewarded);
        configuration.setDaroFullscreenRenderer(true);

        AdResponseParserVast parser = new AdResponseParserVast(vast(companionContent));
        AdLoadListener listener = mock(AdLoadListener.class);
        new CreativeModelsMakerVast(null, listener).makeModels(configuration, parser, parser);

        ArgumentCaptor<CreativeModelsMaker.Result> result = ArgumentCaptor.forClass(CreativeModelsMaker.Result.class);
        verify(listener).onCreativeModelReady(result.capture());
        return result.getValue().creativeModels.get(1);
    }

    private CreativeModel htmlModel() {
        AdUnitConfiguration configuration = new AdUnitConfiguration();
        configuration.setAdFormat(AdFormat.INTERSTITIAL);
        CreativeModel model = new CreativeModel(trackingManager, new OmEventTracker(), configuration);
        model.setName(CreativeModelsMakerVast.HTML_CREATIVE_TAG);
        model.setHtml("<div>ad</div>");
        return model;
    }

    private HTMLCreative createCreative(CreativeModel model) throws Exception {
        CreativeFactory factory = new CreativeFactory(context, model, factoryListener,
                mock(OmAdSessionManager.class), mock(InterstitialManager.class));
        factory.start();
        return (HTMLCreative) factory.getCreative();
    }

    private static VisibilityTrackerResult visibility(boolean visible, boolean shouldFireImpression) {
        return new VisibilityTrackerResult(NativeEventTracker.EventType.IMPRESSION, new ViewExposure(),
                visible, shouldFireImpression);
    }

    private static ArrayList<String> urls(String... urls) {
        return new ArrayList<>(Arrays.asList(urls));
    }

    private static String vast(String companionContent) {
        return "<VAST version='4.0'><Ad id='1'><InLine><AdSystem>test</AdSystem><AdTitle>test</AdTitle>"
                + "<Impression>https://tracker.example/video-impression</Impression>"
                + "<Creatives><Creative><Linear><Duration>00:00:15</Duration>"
                + "<MediaFiles><MediaFile delivery='progressive' type='video/mp4' width='1080' height='1920'>"
                + "https://cdn.example/video.mp4</MediaFile></MediaFiles></Linear></Creative>"
                + "<Creative><CompanionAds><Companion width='1080' height='1920'>" + companionContent
                + "</Companion></CompanionAds></Creative></Creatives></InLine></Ad></VAST>";
    }
}
