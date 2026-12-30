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

package org.prebid.mobile.rendering.session.manager;

import com.iab.omid.library.delightroom.adsession.media.MediaEvents;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.prebid.mobile.rendering.sdk.JSLibraryManager;
import org.prebid.mobile.test.utils.WhiteBox;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.lang.reflect.Constructor;

import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23)
public class OmAdSessionManagerTest {

    private OmAdSessionManager omAdSessionManager;

    @Before
    public void setUp() throws Exception {
        // createNewInstance() requires an activated OM SDK; the paths under test do not use the JS library.
        Constructor<OmAdSessionManager> constructor =
            OmAdSessionManager.class.getDeclaredConstructor(JSLibraryManager.class);
        constructor.setAccessible(true);
        omAdSessionManager = constructor.newInstance((Object) null);
    }

    @Test
    public void videoAdStarted_withPositiveDuration_sendsOmStart() {
        MediaEvents mediaEvents = mock(MediaEvents.class);
        WhiteBox.setInternalState(omAdSessionManager, "mediaEvents", mediaEvents);

        omAdSessionManager.videoAdStarted(15.5f, 0.5f);

        verify(mediaEvents).start(15.5f, 0.5f);
    }

    @Test
    public void videoAdStarted_withNonPositiveDuration_skipsOmStartWithoutThrowing() throws Exception {
        // The real OM SDK MediaEvents throws IllegalArgumentException for a duration that is not positive.
        MediaEvents mediaEvents = spy(createRealMediaEvents());
        WhiteBox.setInternalState(omAdSessionManager, "mediaEvents", mediaEvents);

        // 0 s: VAST <Duration> unparseable or 00:00:00. -0.001 s: empty <Duration>, parsed as -1 ms.
        omAdSessionManager.videoAdStarted(0f, 0.5f);
        omAdSessionManager.videoAdStarted(-0.001f, 0.5f);

        verify(mediaEvents, never()).start(anyFloat(), anyFloat());
    }

    @Test
    public void videoAdStarted_whenOmRejectsTheArguments_doesNotThrow() throws Exception {
        // The real OM SDK MediaEvents throws IllegalArgumentException for a volume outside [0, 1].
        MediaEvents mediaEvents = spy(createRealMediaEvents());
        WhiteBox.setInternalState(omAdSessionManager, "mediaEvents", mediaEvents);

        omAdSessionManager.videoAdStarted(15.5f, 1.5f);

        verify(mediaEvents).start(15.5f, 1.5f);
    }

    @Test
    public void videoAdStarted_whenOmSessionStateIsInvalid_doesNotThrow() {
        MediaEvents mediaEvents = mock(MediaEvents.class);
        doThrow(new IllegalStateException("AdSession is finished")).when(mediaEvents).start(anyFloat(), anyFloat());
        WhiteBox.setInternalState(omAdSessionManager, "mediaEvents", mediaEvents);

        omAdSessionManager.videoAdStarted(15.5f, 0.5f);

        verify(mediaEvents).start(15.5f, 0.5f);
    }

    private static MediaEvents createRealMediaEvents() throws Exception {
        // MediaEvents.createMediaEvents() requires an activated OM SDK. The argument checks in start() run before
        // the ad session is used, so an instance without a session is enough for them.
        Constructor<?> constructor = MediaEvents.class.getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        return (MediaEvents) constructor.newInstance((Object) null);
    }

    // TODO: 03.12.2020 How to test without Powermock static mock
    @Test
    public void test() {}
    // private OmAdSessionManager omAdSessionManager;
    // @Mock
    // AdSession mockAdSession;
    // @Mock
    // JSLibraryManager mockJsLibraryManager;
    //
    // @Before
    // public void setUp() throws IllegalAccessException {
    //     MockitoAnnotations.initMocks(this);
    //
    //     omAdSessionManager = OmAdSessionManager.createNewInstance(mockJsLibraryManager);
    //     WhiteBox.field(OmAdSessionManager.class, "adSession").set(omAdSessionManager, mockAdSession);
    // }
    //
    // @Test
    // public void createInstanceOmNotActive_ReturnNull() {
    //     when(Omid.isActive()).thenReturn(false);
    //     OmAdSessionManager omAdSessionManager = OmAdSessionManager.createNewInstance(mockJsLibraryManager);
    //
    //     assertNull(omAdSessionManager);
    // }
    //
    // @Test
    // public void createInstanceOmActive_ReturnInstance() {
    //     when(Omid.isActive()).thenReturn(true);
    //     OmAdSessionManager omAdSessionManager = OmAdSessionManager.createNewInstance(mockJsLibraryManager);
    //
    //     assertNotNull(omAdSessionManager);
    // }
    //
    // @Test
    // public void activateOmsdkFails_ThrowExceptionAndReturnFalse() {
    //     PowerMockito.doThrow(new ClassNotFoundException("Class not fould")).when(Omid.class);
    //     boolean result = OmAdSessionManager.activateOmSdk(mock(Context.class));
    //
    //     assertFalse(result);
    // }
    //
    // @Test
    // public void initObstructionsTest() {
    //     InternalFriendlyObstruction friendlyObstruction = new InternalFriendlyObstruction(null,
    //                                                                                       InternalFriendlyObstruction.Purpose.VIDEO_CONTROLS,
    //                                                                                       "content");
    //     omAdSessionManager.addObstruction(friendlyObstruction);
    //     verify(mockAdSession).addFriendlyObstruction(null, FriendlyObstructionPurpose.VIDEO_CONTROLS, "content");
    // }
    //
    // @Test
    // public void trackVideoAdEventsTest() throws Exception {
    //
    //     MediaEvents mockVideoAdEvent = mock(MediaEvents.class);
    //     WhiteBox.field(OmAdSessionManager.class, "mediaEvents")
    //                   .set(omAdSessionManager, mockVideoAdEvent);
    //
    //     omAdSessionManager.trackAdVideoEvent(VideoAdEvent.Event.AD_PAUSE);
    //     verify(mockVideoAdEvent).pause();
    //
    //     omAdSessionManager.trackAdVideoEvent(VideoAdEvent.Event.AD_RESUME);
    //     verify(mockVideoAdEvent).resume();
    //
    //     omAdSessionManager.trackAdVideoEvent(VideoAdEvent.Event.AD_SKIP);
    //     verify(mockVideoAdEvent).skipped();
    //
    //     omAdSessionManager.trackAdVideoEvent(VideoAdEvent.Event.AD_COMPLETE);
    //     verify(mockVideoAdEvent).complete();
    //
    //     omAdSessionManager.trackAdVideoEvent(VideoAdEvent.Event.AD_FIRSTQUARTILE);
    //     verify(mockVideoAdEvent).firstQuartile();
    //
    //     omAdSessionManager.trackAdVideoEvent(VideoAdEvent.Event.AD_MIDPOINT);
    //     verify(mockVideoAdEvent).midpoint();
    //
    //     omAdSessionManager.trackAdVideoEvent(VideoAdEvent.Event.AD_THIRDQUARTILE);
    //     verify(mockVideoAdEvent).thirdQuartile();
    //
    //     omAdSessionManager.trackAdVideoEvent(VideoAdEvent.Event.AD_FULLSCREEN);
    //     verify(mockVideoAdEvent).playerStateChange(PlayerState.FULLSCREEN);
    //
    //     omAdSessionManager.trackAdVideoEvent(VideoAdEvent.Event.AD_EXITFULLSCREEN);
    //     verify(mockVideoAdEvent).playerStateChange(PlayerState.NORMAL);
    //
    //     omAdSessionManager.trackAdVideoEvent(VideoAdEvent.Event.AD_CLICK);
    //     verify(mockVideoAdEvent).adUserInteraction(InteractionType.CLICK);
    //
    //     omAdSessionManager.videoAdStarted(0, 0);
    //     verify(mockVideoAdEvent).start(0, 0);
    //
    //     omAdSessionManager.trackVolumeChange(1);
    //     verify(mockVideoAdEvent).volumeChange(1);
    // }
    //
    // @Test
    // public void nonSkippableVideoAdLoadedTest() throws IllegalAccessException {
    //     AdEvents mockAdEvents = PowerMockito.mock(AdEvents.class);
    //     WhiteBox.field(OmAdSessionManager.class, "adEvents")
    //                   .set(omAdSessionManager, mockAdEvents);
    //
    //     omAdSessionManager.nonSkippableStandaloneVideoAdLoaded(false);
    //     VastProperties vastProperties = VastProperties.createVastPropertiesForNonSkippableMedia(false, Position.STANDALONE);
    //     mockAdEvents.loaded(vastProperties);
    // }
    //
    // @Test
    // public void registerAdViewTest() {
    //     View adView = any(View.class);
    //     omAdSessionManager.registerAdView(adView);
    //     verify(mockAdSession).registerAdView(adView);
    // }
    //
    // @Test
    // public void stopAdSessionTest() {
    //     omAdSessionManager.stopAdSession();
    //     verify(mockAdSession).finish();
    // }
    //
    // @Test
    // public void startAdSessionTest() throws IllegalAccessException {
    //     omAdSessionManager.startAdSession();
    //     verify(mockAdSession).start();
    // }
}
