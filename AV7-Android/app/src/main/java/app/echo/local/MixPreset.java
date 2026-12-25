package app.echo.local;

import android.content.Context;
import org.json.JSONObject;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/** Supplemental metadata for the exact imported recording; preserves user artwork. */
public final class MixPreset {
    private MixPreset() { }
    public static void apply(Context context, LibraryStore store) throws Exception {
        JSONObject preset;
        try (InputStream in = context.getAssets().open("creamfields-2012.json")) {
            preset = new JSONObject(new String(Streams.read(in, 256 * 1024), StandardCharsets.UTF_8));
        }
        for (JSONObject song : store.all()) {
            if (!preset.getString("audioHash").equals(song.optString("hash")) || song.optInt("mixPresetRevision") >= preset.getInt("revision")) continue;
            JSONObject patch = new JSONObject().put("mixTracks", preset.getJSONArray("tracks"))
                    .put("mixSource", preset.getString("source")).put("mixTimingNote", preset.getString("timingNote"))
                    .put("mixSummary", preset.getString("summary")).put("lyricsStatus", preset.getString("lyricsStatus"))
                    .put("mixPresetRevision", preset.getInt("revision"));
            patch.put("transcriptUrl", preset.optString("transcriptUrl"));
            if (song.optBoolean("mixTracksEdited")) patch.remove("mixTracks");
            if (song.optString("cover").isEmpty() || song.optString("background").isEmpty()) {
                String name = "creamfields-2012-cover.jpg";
                if (!store.file(name).exists()) {
                    try (InputStream in = context.getAssets().open(name); OutputStream out = new FileOutputStream(store.file(name))) {
                        byte[] bytes = new byte[8192]; int n; while ((n = in.read(bytes)) != -1) out.write(bytes, 0, n);
                    }
                }
                if (song.optString("cover").isEmpty()) patch.put("cover", name);
                if (song.optString("background").isEmpty()) patch.put("background", name);
            }
            store.patch(song.getString("id"), patch);
        }
    }
}
