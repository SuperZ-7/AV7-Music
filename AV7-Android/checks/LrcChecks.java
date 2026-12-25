package app.echo.local;

public final class LrcChecks {
    private static int count;
    private static void check(boolean condition, String name) {
        count++;
        if (!condition) throw new AssertionError(name);
    }
    public static void main(String[] args) {
        check(Lrc.parse(null).lines.isEmpty(), "null input");
        check(Lrc.parse("plain lyrics").lines.isEmpty(), "untimed input");
        check(Lrc.parse("[ar:Avicii]\n[ti:Demo]").indexAt(5_000L) == -1, "metadata only");
        Lrc basic = Lrc.parse("\uFEFF[00:03.250]Third\r\n[00:01.5]First\r[00:02.12]Second\n[00:04] ");
        check(basic.lines.size() == 4, "four timestamps");
        check(basic.lines.get(0).timeMs == 1_500L, "tenths and sort");
        check(basic.lines.get(1).timeMs == 2_120L, "hundredths");
        check(basic.lines.get(2).timeMs == 3_250L, "milliseconds");
        check(basic.lines.get(3).text.isEmpty(), "blank lyric clears line");
        check(basic.indexAt(1_499L) == -1, "before first");
        check(basic.indexAt(1_500L) == 0, "exact boundary");
        check(basic.indexAt(2_119L) == 0, "just before next");
        check(basic.indexAt(2_120L) == 1, "at next");
        check(basic.indexAt(100_000L) == 3, "after end");
        check(basic.indexAt(1_600L) == 0, "seek back");
        check(basic.indexAt(1_700L, 500L) == -1, "user delay positive");
        check(basic.indexAt(2_000L, 500L) == 0, "user delay boundary");
        check(basic.indexAt(1_200L, -500L) == 0, "user advance negative");
        Lrc multi = Lrc.parse("[00:01][00:03]Repeat\n[00:01]译文\n[00:03]Repeat");
        check(multi.lines.size() == 2, "multiple timestamps and merge");
        check(multi.lines.get(0).text.equals("Repeat\n译文"), "translation preserved");
        check(multi.lines.get(1).text.equals("Repeat"), "duplicate text not doubled");
        Lrc offset = Lrc.parse("[00:01]One\n[offset:+500]\n[00:02]Two");
        check(offset.lines.get(0).timeMs == 500L, "global positive offset advances");
        check(offset.lines.get(1).timeMs == 1_500L, "late offset applies globally");
        check(Lrc.parse("[offset:-500]\n[00:01]One").lines.get(0).timeMs == 1_500L, "negative offset delays");
        check(Lrc.parse("[offset:2000]\n[00:01]One").lines.get(0).timeMs == 0L, "clamp negative timestamp");
        check(Lrc.parse("[00:75]Bad\n[not a stamp]\n[00:02]Good").lines.size() == 1, "malformed tags ignored");
        check(Lrc.parse("[01:02:123]Colon").lines.get(0).timeMs == 62_123L, "colon milliseconds");
        check(Lrc.parse("[00:01]Text [chorus]").lines.get(0).text.equals("Text [chorus]"), "lyric bracket text retained");
        check(basic.indexAt(Long.MAX_VALUE, -1L) == 3, "overflow positive saturated");
        check(basic.indexAt(Long.MIN_VALUE, 1L) == -1, "overflow negative saturated");
        boolean immutable = false;
        try { basic.lines.clear(); } catch (UnsupportedOperationException e) { immutable = true; }
        check(immutable, "timeline immutable");
        System.out.println("PASS: " + count + " LRC checks");
    }
}
