package app.echo.local;

import androidx.media3.common.Player;

/** Explicit next always wraps, including a paused queue and repeat-one mode. */
@androidx.media3.common.util.UnstableApi
final class PlaybackNavigation {
    static void next(Player player){
        if(player==null||player.getMediaItemCount()==0)return;
        if(player.hasNextMediaItem())player.seekToNextMediaItem();
        else player.seekToDefaultPosition(0);
    }
}
