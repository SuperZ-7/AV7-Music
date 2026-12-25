package app.echo.local;

import java.io.IOException;
import java.net.URI;
import java.util.LinkedHashSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Accepts a URL or the text produced by a share sheet; validates before networking. */
final class SoundCloudLink {
    private static final Pattern URL = Pattern.compile("https?://[^\\s\\p{Z}<>\\\"\\[\\]()【】（）]+", Pattern.CASE_INSENSITIVE);
    static String parse(String value) throws IOException {
        if (value == null || value.trim().isEmpty()) throw new IOException("请先粘贴 SoundCloud 曲目链接");
        Matcher matches = URL.matcher(value.replace("&amp;", "&").replace("\u200b", "").replace("\ufeff", ""));
        LinkedHashSet<String> links = new LinkedHashSet<>();
        String rejected = "没有找到 SoundCloud 链接；请粘贴曲目或混音的分享链接";
        while (matches.find()) {
            String candidate = matches.group().replaceAll("[。，；！!?、：]+$", "");
            try {
                URI uri = new URI(candidate);
                String host = uri.getHost();
                if (host == null || !(host.equalsIgnoreCase("soundcloud.com") || host.equalsIgnoreCase("www.soundcloud.com") || host.equalsIgnoreCase("m.soundcloud.com") || host.equalsIgnoreCase("on.soundcloud.com"))) continue;
                if (!"https".equalsIgnoreCase(uri.getScheme())) { rejected = "请使用 https:// 开头的 SoundCloud 链接"; continue; }
                if (uri.getUserInfo() != null || uri.getPort() != -1) { rejected = "SoundCloud 链接不能带账号信息或自定义端口"; continue; }
                String path = uri.getPath();
                if (path == null || path.length() < 2 || path.contains("/sets/")) { rejected = "暂不支持歌单或主页，请使用单个曲目或混音链接"; continue; }
                if (!host.equalsIgnoreCase("on.soundcloud.com") && path.substring(1).split("/").length < 2) { rejected = "这是用户主页，请打开具体曲目后复制分享链接"; continue; }
                String normalized = uri.toASCIIString();
                if (!host.equalsIgnoreCase("on.soundcloud.com")) normalized = normalized.replaceFirst("(?i)^https://[^/]+", "https://soundcloud.com");
                links.add(normalized);
            } catch (java.net.URISyntaxException e) { rejected = "链接格式不完整，请重新复制 SoundCloud 分享链接"; }
        }
        if (links.isEmpty()) throw new IOException(rejected);
        if (links.size() > 1) throw new IOException("检测到多个 SoundCloud 链接，请每次导入一个");
        return links.iterator().next();
    }
}
