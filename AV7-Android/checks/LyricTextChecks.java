package app.echo.local;
import java.nio.charset.StandardCharsets;
public final class LyricTextChecks {
    private static int count;
    static void check(boolean ok){ if (!ok) throw new AssertionError("case "+(count+1)); count++; }
    static void reject(Runnable action){
        try { action.run(); throw new AssertionError("expected rejection"); }
        catch (IllegalArgumentException expected) { count++; }
    }
    public static void main(String[] args) {
        String raw = "\uFEFF第一行\r\n\r\n第二行\r第三行 🎵";
        String value = LyricText.normalize(raw);
        check("第一行\n\n第二行\n第三行 🎵".equals(value));
        check(Lrc.parse(value).lines.isEmpty());
        check(value.equals(LyricText.decode(raw.getBytes(StandardCharsets.UTF_8))));
        check(value.equals(LyricText.decode(raw.getBytes(StandardCharsets.UTF_16LE))));
        check(value.equals(LyricText.decode(raw.getBytes(StandardCharsets.UTF_16BE))));
        String timed = "[00:01.50]示例\r\n[00:03.00]示例二";
        Lrc lrc = Lrc.parse(LyricText.decode(timed.getBytes(StandardCharsets.UTF_8)));
        check(lrc.lines.size()==2 && lrc.lines.get(0).timeMs==1500 && lrc.indexAt(3000)==1);
        check(LyricText.normalize("a".repeat(8000)).length()==8000);
        reject(()->LyricText.normalize("\uFEFF \n\t　"));
        reject(()->LyricText.decode(new byte[]{0,1,2,3}));
        reject(()->LyricText.decode(new byte[]{(byte)0xc0}));
        reject(()->LyricText.decode(new byte[LyricText.MAX_BYTES+1]));
        reject(()->LyricText.normalize("文".repeat(360000)));
        System.out.println(count+" LyricText checks passed");
    }
}
