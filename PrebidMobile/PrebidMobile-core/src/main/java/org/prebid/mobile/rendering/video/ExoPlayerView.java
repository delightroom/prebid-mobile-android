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

package org.prebid.mobile.rendering.video;

import android.content.Context;
import android.net.Uri;
import android.view.LayoutInflater;
import android.widget.FrameLayout;
import android.widget.RelativeLayout;
import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.ui.PlayerView;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.common.util.Util;
import org.prebid.mobile.LogUtil;
import org.prebid.mobile.core.R;
import org.prebid.mobile.api.exceptions.AdException;
import org.prebid.mobile.daro.DaroRenderException;
import org.prebid.mobile.configuration.AdUnitConfiguration;
import org.prebid.mobile.rendering.listeners.VideoCreativeViewListener;
import org.prebid.mobile.rendering.video.vast.VASTErrorCodes;

@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public class ExoPlayerView extends FrameLayout implements VideoPlayerView {

    private static final String TAG = "ExoPlayerView";
    public static final float DEFAULT_INITIAL_VIDEO_VOLUME = 1.0f;

    @NonNull private final VideoCreativeViewListener videoCreativeViewListener;
    private AdViewProgressUpdateTask adViewProgressUpdateTask;
    private AdUnitConfiguration config;
    private ExoPlayer player;
    private final PlayerView playerView;

    private Uri videoUri;

    private long vastVideoDuration = -1;
    private boolean preparingStillFrame;
    private boolean playerPrepared;
    private boolean stillFrameMode;
    private boolean playbackRequested;
    private boolean bannerPlaybackCompleted;
    private Runnable stillFrameReady;

    public ExoPlayerView(
            Context context,
            @NonNull VideoCreativeViewListener videoCreativeViewListener
    ) {
        super(context);
        // Both ExoPlayer and Media3 publish exo_player_view. Select our layout before
        // constructing PlayerView so the host app's merged resource cannot replace it.
        playerView = (PlayerView) LayoutInflater.from(context).inflate(R.layout.daro_exo_player, this, false);
        addView(playerView);
        this.videoCreativeViewListener = videoCreativeViewListener;
    }

    private final Player.Listener eventListener = new Player.Listener() {

        @Override
        public void onPlayerError(PlaybackException error) {
            stillFrameReady = null;
            videoCreativeViewListener.onFailure(new DaroRenderException("player_error", playerPrepared ? "unknown" : "player_prepare", "Video player failed", error,
                    error.errorCode, null, "media3"));
        }

        @Override
        public void onPlaybackStateChanged(int playbackState) {
            if (player == null) {
                LogUtil.debug(TAG, "onPlayerStateChanged(): Skipping state handling. Player is null");
                return;
            }
            switch (playbackState) {
                case Player.STATE_READY:
                    playerPrepared = true;
                    if (preparingStillFrame || ((stillFrameMode || isDaroFullscreenVideo()) && !playbackRequested)) {
                        player.setPlayWhenReady(false);
                        // Banners are loaded before the host attaches them, and no frame renders without a window.
                        // A prepared player is the load signal; the paused first frame appears once attached.
                        Runnable ready = stillFrameReady;
                        stillFrameReady = null;
                        if (preparingStillFrame && ready != null) ready.run();
                        return;
                    }
                    player.setPlayWhenReady(true);
                    initUpdateTask();
                    break;
                case Player.STATE_ENDED:
                    if (isBannerVideo()) finishBannerPlayback();
                    else videoCreativeViewListener.onDisplayCompleted();
                    break;
            }
        }
    };

    @Override
    public void mute() {
        setVolume(0);
    }

    @Override
    public boolean isPlaying() {
        return player != null && player.getPlayWhenReady();
    }

    @Override
    public void unMute() {
        setVolume(DEFAULT_INITIAL_VIDEO_VOLUME);
    }

    @Override
    public void start(float initialVolume) {
        LogUtil.debug(TAG, "Called start");
        preparingStillFrame = false;
        playbackRequested = true;
        stillFrameReady = null;
        initLayout();
        initPlayer(initialVolume);
        preparePlayer(true);
        trackInitialStartEvent();
    }

    /** Prepares the player paused at its first frame without starting playback or VAST playback tracking; onReady runs once the player is ready. */
    public void prepareStillFrame(@NonNull Runnable onReady) {
        if (videoUri == null) {
            videoCreativeViewListener.onFailure(new DaroRenderException("player_error", "player_prepare", "Video URI unavailable", null,
                    null, null, "media3"));
            return;
        }
        preparingStillFrame = true;
        stillFrameMode = true;
        stillFrameReady = onReady;
        initLayout();
        initPlayer(0);
        player.setVolume(0);
        player.setPlayWhenReady(false);
        preparePlayer(true);
    }

    @Override
    public void setVastVideoDuration(long duration) {
        vastVideoDuration = duration;
    }

    @Override
    public long getCurrentPosition() {
        if (player == null) {
            return -1;
        }
        return player.getContentPosition();
    }

    @Override
    public void setVideoUri(Uri uri) {
        videoUri = uri;
    }

    @Override
    public int getDuration() {
        return (int) player.getDuration();
    }

    @Override
    public float getVolume() {
        return player.getVolume();
    }

    void setAdUnitConfiguration(AdUnitConfiguration config) {
        this.config = config;
    }

    @Override
    public void resume() {
        LogUtil.debug(TAG, "Called resume");
        if (preparingStillFrame) {
            return;
        }
        if (stillFrameMode && player != null) {
            playbackRequested = true;
            player.setVolume(0);
            player.setPlayWhenReady(true);
            videoCreativeViewListener.onEvent(VideoAdEvent.Event.AD_RESUME);
            return;
        }
        if (isDaroFullscreenVideo()) {
            playbackRequested = true;
            if (player != null) player.setPlayWhenReady(true);
        } else {
            preparePlayer(false);
        }
        videoCreativeViewListener.onEvent(VideoAdEvent.Event.AD_RESUME);
    }

    @Override
    public void pause() {
        LogUtil.debug(TAG, "Called pause");
        if (preparingStillFrame || (stillFrameMode && !playbackRequested)) {
            return;
        }
        if (player != null) {
            if (stillFrameMode || isDaroFullscreenVideo()) {
                playbackRequested = false;
                player.setPlayWhenReady(false);
            } else {
                player.stop();
            }
            videoCreativeViewListener.onEvent(VideoAdEvent.Event.AD_PAUSE);
        }
    }

    @Override
    public void forceStop() {
        if (isBannerVideo()) {
            finishBannerPlayback();
            return;
        }
        destroy();
        videoCreativeViewListener.onDisplayCompleted();
    }

    private boolean isDaroFullscreenVideo() {
        return config != null && config.isDaroFullscreenRenderer();
    }

    private boolean isBannerVideo() {
        return config != null && org.prebid.mobile.daro.DaroBannerCompanionModel.isInBanner(config);
    }

    private void finishBannerPlayback() {
        if (bannerPlaybackCompleted) return;
        bannerPlaybackCompleted = true;
        playbackRequested = false;
        killUpdateTask();
        // VAST duration can precede STATE_ENDED. Preserve the surface in either completion path.
        if (player != null) player.setPlayWhenReady(false);
        videoCreativeViewListener.onDisplayCompleted();
    }

    @Override
    public void destroy() {
        LogUtil.debug(TAG, "Called destroy");
        stillFrameReady = null;
        killUpdateTask();
        if (player != null) {
            player.stop();
            player.removeListener(eventListener);
            playerView.setPlayer(null);
            player.release();
            player = null;
        }
    }

    @VisibleForTesting
    void setVolume(float volume) {
        if (player != null && volume >= 0.0f) {
            videoCreativeViewListener.onVolumeChanged(volume);
            player.setVolume(volume);
        }
    }

    @Override
    public void stop() {
        stillFrameReady = null;
        if (player != null) {
            player.stop();
            player.clearMediaItems();
        }
    }

    private void initLayout() {
        RelativeLayout.LayoutParams playerLayoutParams = new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.MATCH_PARENT,
                RelativeLayout.LayoutParams.MATCH_PARENT);
        playerLayoutParams.addRule(RelativeLayout.CENTER_IN_PARENT);
        setLayoutParams(playerLayoutParams);
    }

    private void initPlayer(float initialVolume) {
        if (player != null) {
            LogUtil.debug(TAG, "Skipping initPlayer(): Player is already initialized.");
            return;
        }
        player = new ExoPlayer.Builder(getContext()).build();
        player.addListener(eventListener);
        playerView.setPlayer(this.player);
        player.setVolume(initialVolume);
    }

    private void initUpdateTask() {
        if (adViewProgressUpdateTask != null) {
            LogUtil.debug(TAG, "initUpdateTask: AdViewProgressUpdateTask is already initialized. Skipping.");
            return;
        }

        try {
            adViewProgressUpdateTask = new AdViewProgressUpdateTask(
                    videoCreativeViewListener,
                    (int) player.getDuration(),
                    config
            );
            adViewProgressUpdateTask.setVastTagDuration(vastVideoDuration);
            adViewProgressUpdateTask.execute();
        }
        catch (AdException e) {
            e.printStackTrace();
        }
    }

    @VisibleForTesting
    void preparePlayer(boolean resetPosition) {
        ProgressiveMediaSource extractorMediaSource = buildMediaSource(videoUri);
        if (extractorMediaSource == null || player == null) {
            LogUtil.debug(TAG, "preparePlayer(): ExtractorMediaSource or ExoPlayer is null. Skipping prepare.");
            return;
        }
        player.setMediaSource(extractorMediaSource, resetPosition);
        player.prepare();
    }

    private ProgressiveMediaSource buildMediaSource(Uri uri) {
        if (uri == null) {
            return null;
        }
        MediaItem mediaItem = new MediaItem.Builder().setUri(uri).build();
        return new ProgressiveMediaSource.Factory(
                new DefaultDataSource.Factory(getContext(), new DefaultHttpDataSource.Factory()
                        .setUserAgent(Util.getUserAgent(getContext(), "PrebidRenderingSDK"))))
                .createMediaSource(mediaItem);
    }

    private void killUpdateTask() {
        if (adViewProgressUpdateTask != null) {
            adViewProgressUpdateTask.cancel(true);
            adViewProgressUpdateTask = null;
        }
    }

    private void trackInitialStartEvent() {
        if (videoUri != null && player != null && player.getCurrentPosition() == 0) {
            videoCreativeViewListener.onEvent(VideoAdEvent.Event.AD_CREATIVEVIEW);
            videoCreativeViewListener.onEvent(VideoAdEvent.Event.AD_START);
        }
    }
}
