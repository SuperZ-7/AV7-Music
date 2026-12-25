package app.echo.local;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;
import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Owns playback independently of the Activity. Media3 supplies the media notification,
 * lock-screen controls and headset commands for this session. */
@UnstableApi
public final class PlaybackService extends MediaSessionService {
    private static final String TAG = "ECHO.Playback";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService statisticsWriter = Executors.newSingleThreadExecutor();
    private ExoPlayer player;
    private MediaSession session;
    private LibraryStore store;
    private PlaybackResume resume;
    private String listeningId;
    private MediaItem listeningItem;
    private int listeningIndex = -1;
    private boolean wasPlaying, playCounted;
    private long sampleAt, sessionMs, pendingMs;
    private long thresholdMs = 30_000L;
    private int ticks;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            accountElapsed();
            updateThreshold();
            if (++ticks % 5 == 0 || (!playCounted && sessionMs >= thresholdMs)) flushStatistics();
            if (ticks % 5 == 0) resume.save(player);
            main.postDelayed(this, 1000L);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        store = new LibraryStore(this);
        resume = new PlaybackResume(this);
        player = new ExoPlayer.Builder(this).build();
        player.setRepeatMode(Player.REPEAT_MODE_ALL);
        player.setAudioAttributes(new AudioAttributes.Builder()
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).setUsage(C.USAGE_MEDIA).build(), true);
        player.setHandleAudioBecomingNoisy(true);
        player.setWakeMode(C.WAKE_MODE_LOCAL);
        sampleAt = SystemClock.elapsedRealtime();
        player.addListener(new Player.Listener() {
            @Override public void onMediaItemTransition(MediaItem item, int reason) {
                // Editing the current cover/title replaces its MediaItem. Keep the
                // listening session when only that same queue entry is updated.
                // A repeat or another queue entry still starts a fresh session.
                boolean metadataReplacement = reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED
                        && item != null && listeningItem != null
                        && item.mediaId.equals(listeningId)
                        && player.getCurrentMediaItemIndex() == listeningIndex
                        && item.localConfiguration != null && listeningItem.localConfiguration != null
                        && Objects.equals(item.localConfiguration.uri, listeningItem.localConfiguration.uri);
                if (metadataReplacement) {
                    accountElapsed();
                    listeningItem = item;
                    updateThreshold();
                    wasPlaying = player.isPlaying();
                    return;
                }
                // Includes repeat transitions and two queue entries that share the same mediaId.
                // Pausing/resuming and seeking within one item do not start another session.
                accountElapsed();
                flushStatistics();
                listeningId = item == null ? null : item.mediaId;
                listeningItem = item;
                listeningIndex = player.getCurrentMediaItemIndex();
                sessionMs = pendingMs = 0L;
                playCounted = false;
                thresholdMs = 30_000L;
                updateThreshold();
                sampleAt = SystemClock.elapsedRealtime();
                wasPlaying = player.isPlaying();
            }

            @Override public void onIsPlayingChanged(boolean isPlaying) {
                accountElapsed();
                updateThreshold();
                wasPlaying = isPlaying;
                if (!isPlaying) { flushStatistics(); resume.save(player); }
            }

            @Override public void onPlaybackStateChanged(int playbackState) {
                // Duration becomes known when preparing. Even a clip shorter than
                // the one-second statistics timer receives its half-duration rule.
                updateThreshold();
            }

            @Override public void onPositionDiscontinuity(Player.PositionInfo oldPosition,
                    Player.PositionInfo newPosition, int reason) {
                if (oldPosition.mediaItem != null) resume.oldPosition(oldPosition.mediaItem.mediaId, oldPosition.positionMs);
                resume.save(player);
                // The amount sought is never used for statistics. Only wall time during
                // isPlaying=true is accumulated, so a jump to the end cannot add minutes.
                accountElapsed();
            }
        });
        PendingIntent activity = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        session = new MediaSession.Builder(this, player).setSessionActivity(activity).build();
        try { resume.restore(player, store); } catch (Exception e) { Log.w(TAG, "无法恢复上次播放进度", e); }
        main.postDelayed(ticker, 1000L);
    }

    @Override public MediaSession onGetSession(MediaSession.ControllerInfo controllerInfo) {
        // Our UI and trusted platform controllers can connect. Other installed apps do
        // not receive playlist mutation commands or access to private media file URIs.
        return getPackageName().equals(controllerInfo.getPackageName()) || controllerInfo.isTrusted()
                ? session : null;
    }

    private void accountElapsed() {
        long now = SystemClock.elapsedRealtime();
        if (wasPlaying && listeningId != null && !listeningId.isEmpty()) {
            long elapsed = Math.max(0L, now - sampleAt);
            sessionMs += elapsed;
            pendingMs += elapsed;
        }
        sampleAt = now;
    }

    private void updateThreshold() {
        if (player == null) return;
        long duration = player.getDuration();
        if (duration != C.TIME_UNSET && duration > 0L) thresholdMs = Math.min(30_000L, Math.max(1L, duration / 2L));
    }

    private void flushStatistics() {
        if (listeningId == null || listeningId.isEmpty()) return;
        boolean count = !playCounted && sessionMs >= thresholdMs;
        if (pendingMs <= 0L && !count) return;
        final String id = listeningId;
        final long elapsed = pendingMs;
        final boolean newPlay = count;
        pendingMs = 0L;
        if (count) playCounted = true;
        // Serial writes preserve ordering and keep JSON/file I/O away from the player
        // application thread. AtomicFile protects the library against partial writes.
        statisticsWriter.execute(() -> {
            try { store.record(id, elapsed, newPlay); }
            catch (IOException e) { Log.e(TAG, "无法保存收听统计", e); }
        });
    }

    @Override public void onTaskRemoved(Intent intent) { resume.save(player); super.onTaskRemoved(intent); }

    @Override public void onDestroy() {
        resume.save(player);
        main.removeCallbacks(ticker);
        accountElapsed();
        flushStatistics();
        wasPlaying = false;
        if (session != null) {
            session.getPlayer().release();
            session.release();
            session = null;
        }
        statisticsWriter.shutdown(); // queued checkpoints are allowed to finish
        super.onDestroy();
    }
}
