package app.echo.local;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

final class LyricText {
    static final int MAX_BYTES = 1024 * 1024;

    static String decode(byte[] data) {
        if (data.length > MAX_BYTES) throw new IllegalArgumentException("歌词文件不能超过 1 MB");
        boolean bom16 = data.length >= 2 && ((data[0] == -1 && data[1] == -2)
                || (data[0] == -2 && data[1] == -1));
        Charset charset = bom16 ? StandardCharsets.UTF_16 : StandardCharsets.UTF_8;
        try {
            return normalize(charset.newDecoder().decode(ByteBuffer.wrap(data)).toString());
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("无法识别文件编码，请另存为 UTF-8 或直接粘贴歌词");
        }
    }

    static String normalize(String raw) {
        if (raw.length() > MAX_BYTES) throw new IllegalArgumentException("歌词不能超过 1 MB");
        String value = raw.replace("\r\n", "\n").replace('\r', '\n');
        if (value.startsWith("\uFEFF")) value = value.substring(1);
        boolean hasText = false;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (Character.isISOControl(ch) && ch != '\n' && ch != '\t')
                throw new IllegalArgumentException("请使用纯文本 TXT 或 LRC 歌词");
            if (!Character.isWhitespace(ch) && !Character.isSpaceChar(ch) && Character.getType(ch) != Character.FORMAT)
                hasText = true;
        }
        if (!hasText) throw new IllegalArgumentException("请输入歌词内容");
        if (value.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES)
            throw new IllegalArgumentException("歌词不能超过 1 MB");
        return value;
    }
}
