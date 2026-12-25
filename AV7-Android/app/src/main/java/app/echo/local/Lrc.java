package app.echo.local;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure-Java LRC parser and binary-search timeline. The standard LRC file offset
 * advances lyrics for positive values. A userDelayMs argument instead delays them. */
public final class Lrc {
    private static final Pattern TIME = Pattern.compile("\\[(\\d{1,6}):([0-5]?\\d)(?:[.:](\\d{1,3}))?\\]");
    private static final Pattern OFFSET = Pattern.compile("\\[offset:([+-]?\\d{1,9})\\]", Pattern.CASE_INSENSITIVE);
    public final List<Line> lines;

    public static final class Line {
        public final long timeMs;
        public final String text;
        private Line(long timeMs, String text) { this.timeMs = timeMs; this.text = text; }
    }

    private Lrc(List<Line> lines) { this.lines = Collections.unmodifiableList(lines); }

    public static Lrc parse(String source) {
        if (source == null || source.isEmpty()) return new Lrc(new ArrayList<>());
        source = source.replace("\uFEFF", "");
        long fileOffset = 0L;
        Matcher offsets = OFFSET.matcher(source);
        while (offsets.find()) fileOffset = Long.parseLong(offsets.group(1));
        List<Line> timed = new ArrayList<>();
        for (String raw : source.split("\\r\\n|\\r|\\n")) {
            Matcher timestamps = TIME.matcher(raw);
            List<Long> times = new ArrayList<>();
            while (timestamps.find()) {
                long time = Long.parseLong(timestamps.group(1)) * 60_000L
                        + Long.parseLong(timestamps.group(2)) * 1000L;
                String fraction = timestamps.group(3);
                if (fraction != null) {
                    long value = Long.parseLong(fraction);
                    time += fraction.length() == 1 ? value * 100L : fraction.length() == 2 ? value * 10L : value;
                }
                times.add(Math.max(0L, time - fileOffset));
            }
            if (times.isEmpty()) continue;
            String text = OFFSET.matcher(TIME.matcher(raw).replaceAll("")).replaceAll("").trim();
            for (long time : times) timed.add(new Line(time, text));
        }
        timed.sort(Comparator.comparingLong(line -> line.timeMs));
        // Equal timestamps are common for translations. Preserve all their text in
        // one timeline entry, rather than silently displaying only the last one.
        List<Line> merged = new ArrayList<>();
        for (Line line : timed) {
            if (!merged.isEmpty() && merged.get(merged.size() - 1).timeMs == line.timeMs) {
                Line prior = merged.remove(merged.size() - 1);
                String text = prior.text.isEmpty() ? line.text
                        : line.text.isEmpty() || prior.text.equals(line.text) ? prior.text : prior.text + "\n" + line.text;
                merged.add(new Line(line.timeMs, text));
            } else merged.add(line);
        }
        return new Lrc(merged);
    }

    public int indexAt(long playbackMs) { return indexAt(playbackMs, 0L); }

    /** Inverse of the display timeline, including the user's delay and safe bounds. */
    public static long seekTime(long lineMs, long userDelayMs, long durationMs) {
        long target;
        try { target=Math.addExact(lineMs,userDelayMs); }
        catch(ArithmeticException e){target=userDelayMs>0?Long.MAX_VALUE:Long.MIN_VALUE;}
        return Math.max(0L, durationMs>0?Math.min(target,durationMs):target);
    }

    /** Returns -1 before the first lyric and the most recent entry otherwise.
     * Positive user delay shows each lyric later; seeking backward works directly. */
    public int indexAt(long playbackMs, long userDelayMs) {
        long target;
        try { target = Math.subtractExact(playbackMs, userDelayMs); }
        catch (ArithmeticException e) { target = userDelayMs < 0L ? Long.MAX_VALUE : Long.MIN_VALUE; }
        int low = 0, high = lines.size() - 1, result = -1;
        while (low <= high) {
            int mid = low + (high - low) / 2;
            if (lines.get(mid).timeMs <= target) { result = mid; low = mid + 1; }
            else high = mid - 1;
        }
        return result;
    }
}
