package app.echo.local;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;
import com.google.common.util.concurrent.ListenableFuture;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Native Android UI. Imported media/images are private copies; no broad storage permission. */
@androidx.media3.common.util.UnstableApi
public final class MainActivity extends Activity {
    private static final int IMPORT_MEDIA = 100, COVER = 101, SONG_BACKGROUND = 102,
            GLOBAL_BACKGROUND = 103, LYRICS = 104, EXPORT_BACKUP = 105, RESTORE_BACKUP = 106, YOUTUBE_LOGIN = 107;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private LibraryStore store;
    private MediaImporter importer;
    private SharedPreferences preferences;
    private ListenableFuture<MediaController> controllerFuture;
    private MediaController controller;
    private List<JSONObject> songs = new ArrayList<>();
    private String page = "音乐库", selectedId = "", imageSongId = "";
    private LinearLayout body, miniPlayer;
    private TextView status, miniTitle, timeLabel;
    private LinearLayout taskPanel;
    private TextView taskLabel;
    private ProgressBar taskBar;
    private String taskMessage="", assistantSongId="", assistantQuestion="";
    private SeekBar position;
    private Button playButton, miniPlayButton;
    private EditText editTitle, editArtist, editAlbum;
    private boolean busy, seeking, dark;
    private int foreground, secondary, backgroundColor, cardColor, accent;
    private Typeface typeface;
    private float textScale;
    private Lrc currentLyrics = Lrc.parse("");
    private int activeLyric = -1;
    private final List<TextView> lyricViews = new ArrayList<>();
    private ScrollView lyricScroll;
    private boolean lyricsPage;
    private TextView chapterLabel;
    private final Runnable ticker = new Runnable() {
        @Override public void run() { updatePlayer(); main.postDelayed(this, 500); }
    };
    private interface Task<T> { T run() throws Exception; }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        AppNetwork.configure(this);
        store = new LibraryStore(this); importer = new MediaImporter(this);
        preferences = getSharedPreferences("appearance", MODE_PRIVATE);
        // Remove only the retired login session; music and other provider keys stay intact.
        getSharedPreferences("chatgpt_connection",MODE_PRIVATE).edit().clear().apply();
        try {java.security.KeyStore keys=java.security.KeyStore.getInstance("AndroidKeyStore");keys.load(null);if(keys.containsAlias("echo.chatgpt.oauth.v1"))keys.deleteEntry("echo.chatgpt.oauth.v1");}catch(Exception ignored){}
        try { MixPreset.apply(this, store); } catch (Exception e) { android.util.Log.w("AV7", "混音补充资料加载失败", e); }
        if (state != null) { page = state.getString("page", "音乐库"); selectedId = state.getString("selectedId", ""); imageSongId = state.getString("imageSongId", ""); }
        if (state != null) lyricsPage=state.getBoolean("lyricsPage",false);
        if (state != null) { libraryAll=state.getBoolean("libraryAll",false);collectionId=state.getString("collectionId",""); }
        reloadSongs(); render();
        SessionToken token = new SessionToken(this, new ComponentName(this, PlaybackService.class));
        controllerFuture = new MediaController.Builder(this, token).buildAsync();
        controllerFuture.addListener(() -> {
            try {
                controller = controllerFuture.get();
                controller.addListener(new Player.Listener() {
                    @Override public void onMediaItemTransition(MediaItem item, int reason) {
                        if (item != null && page.equals("播放")) selectedId = item.mediaId;
                        if (page.equals("播放")) render(); else updatePlayer();
                    }
                    @Override public void onEvents(Player player, Player.Events events) { updatePlayer(); }
                });
                updatePlayer();
            } catch (Exception e) { error("播放器连接失败", e); }
        }, command -> main.post(command));
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 200);
        handleSharedMedia(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent); setIntent(intent);
        if (page.equals("编辑资料") && !saveEditor(false)) return;
        handleSharedMedia(intent);
    }
    private void handleSharedMedia(Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) return;
        Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
        if (uri == null) return;
        // Consume once so a screen rotation cannot import the same shared file again.
        intent.removeExtra(Intent.EXTRA_STREAM);
        importMedia(uri);
    }

    @Override protected void onStart() { super.onStart(); main.removeCallbacks(ticker); main.post(ticker); }
    @Override protected void onStop() { main.removeCallbacks(ticker); super.onStop(); }
    @Override protected void onDestroy() {
        main.removeCallbacks(ticker);
        if (controllerFuture != null) MediaController.releaseFuture(controllerFuture);
        worker.shutdown(); super.onDestroy();
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        if (page.equals("编辑资料")) saveEditor(false);
        out.putString("page", page); out.putString("selectedId", selectedId); out.putString("imageSongId", imageSongId); super.onSaveInstanceState(out);
        out.putBoolean("lyricsPage",lyricsPage);
        out.putBoolean("libraryAll",libraryAll);out.putString("collectionId",collectionId);
    }
    @Override public void onBackPressed() {
        if (page.equals("编辑资料") && !saveEditor(false)) return;
        if (!page.equals("音乐库")) { page = "音乐库"; render(); }
        else if(libraryAll||!collectionId.isEmpty()){libraryAll=false;collectionId="";render();}
        else super.onBackPressed();
    }

    private void reloadSongs() {
        try { songs = store.all(); }
        catch (Exception e) { error("无法读取音乐库", e); }
    }
    private JSONObject song(String id) { for (JSONObject value : songs) if (value.optString("id").equals(id)) return value; return null; }
    private JSONObject activeSong() {
        MediaItem item = controller == null ? null : controller.getCurrentMediaItem();
        return song(item == null ? selectedId : item.mediaId);
    }
    private void colors() {
        String theme = preferences.getString("theme", "system");
        dark = theme.equals("dark") || (theme.equals("system") &&
                (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES);
        foreground = Color.parseColor(dark ? "#F1F3EF" : "#20342C");
        secondary = Color.parseColor(dark ? "#B1BDB6" : "#68796F");
        backgroundColor = Color.parseColor(dark ? "#142019" : "#F4F2EA");
        cardColor = Color.parseColor(dark ? "#223329" : "#FFFEF8");
        String palette = preferences.getString("palette", "forest");
        accent = Color.parseColor(palette.equals("ocean") ? (dark ? "#94BDCF" : "#37647B") :
                palette.equals("rose") ? (dark ? "#D6A6B3" : "#925B6C") : (dark ? "#A1C4AF" : "#366951"));
        String font = preferences.getString("font", "system");
        typeface = font.equals("serif") ? Typeface.SERIF : font.equals("sans") ? Typeface.SANS_SERIF : Typeface.DEFAULT;
        textScale = Math.max(.85f, Math.min(1.3f, preferences.getFloat("size", 1f)));
    }
    private int dp(float value) { return (int) (value * getResources().getDisplayMetrics().density + .5f); }
    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable(); drawable.setColor(color); drawable.setCornerRadius(dp(radius)); return drawable;
    }
    private LinearLayout vertical() { LinearLayout layout = new LinearLayout(this); layout.setOrientation(LinearLayout.VERTICAL); return layout; }
    private TextView label(String value, float size, int color) {
        TextView text = new TextView(this); text.setText(value); text.setTextSize(size * textScale); text.setTextColor(color);
        text.setTypeface(typeface); text.setPadding(0, dp(4), 0, dp(4)); return text;
    }
    private TextView text(String value) { return label(value, 15, foreground); }
    private Button button(String value, Runnable action) {
        Button button = new Button(this); button.setText(value); button.setTextSize(14 * textScale); button.setTypeface(typeface);
        button.setAllCaps(false); button.setTextColor(foreground); button.setBackgroundTintList(null);
        button.setMinHeight(dp(48)); button.setPadding(dp(12),dp(8),dp(12),dp(8));
        GradientDrawable shape=rounded(cardColor,12);shape.setStroke(dp(1),dark?0x334C7761:0x226B8072);button.setBackground(shape);
        button.setOnClickListener(v -> action.run()); return button;
    }
    private Button primary(String value,Runnable action){Button result=button(value,action);result.setBackground(rounded(accent,12));double brightness=.299*Color.red(accent)+.587*Color.green(accent)+.114*Color.blue(accent);result.setTextColor(brightness>155?Color.rgb(16,24,20):Color.WHITE);return result;}
    private void section(LinearLayout target,String number,String title,String subtitle){
        LinearLayout line=row();TextView index=label(number,13,accent);index.setGravity(Gravity.CENTER);index.setBackground(rounded(dark?0x334E9270:0x176B967E,10));line.addView(index,new LinearLayout.LayoutParams(dp(34),dp(34)));
        LinearLayout copy=vertical();copy.setPadding(dp(12),0,0,0);TextView heading=label(title,19,foreground);heading.setTypeface(typeface,Typeface.BOLD);copy.addView(heading);if(!subtitle.isEmpty())copy.addView(label(subtitle,12,secondary));line.addView(copy,new LinearLayout.LayoutParams(0,-2,1));target.addView(line);gap(target,12);
    }
    private void taskState(String message){taskMessage=message;if(status!=null)status.setText(message);if(taskPanel!=null)taskPanel.setVisibility(busy?View.VISIBLE:View.GONE);if(taskLabel!=null)taskLabel.setText(message);if(taskBar!=null){java.util.regex.Matcher percent=java.util.regex.Pattern.compile("(\\d{1,3})%").matcher(message);boolean known=percent.find();taskBar.setIndeterminate(!known);if(known)taskBar.setProgress(Math.min(100,Integer.parseInt(percent.group(1))));}}
    private void gap(LinearLayout layout, int height) { View spacer = new View(this); layout.addView(spacer, new LinearLayout.LayoutParams(1, dp(height))); }
    private void heading(String title, String subtitle) {
        body.addView(label(title, 28, foreground)); if (!subtitle.isEmpty()) body.addView(label(subtitle, 13, secondary)); gap(body, 14);
    }
    private LinearLayout card() {
        LinearLayout layout = vertical(); layout.setPadding(dp(16), dp(14), dp(16), dp(14)); layout.setBackground(rounded(cardColor, 18));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2); params.bottomMargin = dp(12); body.addView(layout, params); return layout;
    }
    private LinearLayout row() { LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL); return row; }
    private void pair(LinearLayout target, String a, Runnable aa, String b, Runnable bb) {
        LinearLayout row = row(); row.addView(button(a, aa), new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(button(b, bb), new LinearLayout.LayoutParams(0, -2, 1)); target.addView(row);
    }

    private void render() {
        colors(); position = null; timeLabel = null; playButton = null; chapterLabel = null; editTitle = editArtist = editAlbum = null;
        lyricViews.clear(); lyricScroll = null; activeLyric = -1;
        FrameLayout root = new FrameLayout(this); root.setBackgroundColor(backgroundColor);
        String backgroundName = preferences.getString("globalBackground", "");
        JSONObject active = activeSong();
        if (page.equals("播放") && active != null && !active.optString("background").isEmpty()) backgroundName = active.optString("background");
        if (!backgroundName.isEmpty()) {
            ImageView image = new ImageView(this); image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            try { image.setImageBitmap(BitmapFactory.decodeFile(store.file(backgroundName).getPath())); } catch (Exception ignored) { }
            root.addView(image, new FrameLayout.LayoutParams(-1, -1));
            if(page.equals("播放") && Build.VERSION.SDK_INT>=31)image.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(dp(24),dp(24),android.graphics.Shader.TileMode.CLAMP));
            View shade = new View(this); shade.setBackgroundColor(dark ? 0xDB142019 : 0xDBF4F2EA); root.addView(shade, new FrameLayout.LayoutParams(-1, -1));
        }
        LinearLayout screen = vertical(); root.addView(screen, new FrameLayout.LayoutParams(-1, -1));
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom()); return insets;
        });
        getWindow().getDecorView().setSystemUiVisibility(dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        LinearLayout brand = row(); brand.setPadding(dp(20), dp(12), dp(20), dp(4));
        TextView name = label("AV7", 15, accent); name.setTypeface(typeface, Typeface.BOLD); brand.addView(name);
        status = label(busy ? "处理中…" : "本地音乐播放器", 11, secondary);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(0, -2, 1); status.setGravity(Gravity.END); brand.addView(status, statusParams); screen.addView(brand);
        taskPanel=vertical();taskPanel.setPadding(dp(20),dp(8),dp(20),dp(8));taskLabel=label(taskMessage,13,accent);taskPanel.addView(taskLabel);taskBar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);taskBar.setMax(100);taskBar.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));taskPanel.addView(taskBar,new LinearLayout.LayoutParams(-1,dp(8)));taskPanel.setVisibility(busy?View.VISIBLE:View.GONE);screen.addView(taskPanel);if(busy)taskState(taskMessage);
        body = vertical(); body.setPadding(dp(20), dp(14), dp(20), dp(20));
        if (page.equals("播放")) { brand.setVisibility(View.GONE); screen.addView(body, new LinearLayout.LayoutParams(-1, 0, 1)); }
        else { ScrollView scroll = new ScrollView(this); scroll.setFillViewport(true); scroll.addView(body); screen.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1)); }
        switch (page) {
            case "导入": renderImport(); break;
            case "统计": renderStats(); break;
            case "设置": renderSettings(); break;
            case "资料助手": renderAiAssistant(); break;
            case "播放": renderPlayer(); break;
            case "编辑资料": renderEditor(); break;
            default: renderLibrary();
        }
        miniPlayer = row(); miniPlayer.setPadding(dp(18), dp(4), dp(10), dp(4)); miniPlayer.setBackgroundColor(cardColor);
        miniTitle = label("", 13, foreground); miniTitle.setMaxLines(2);
        miniTitle.setOnClickListener(v -> { if (activeSong() != null) { page = "播放"; render(); } });
        miniPlayer.addView(miniTitle, new LinearLayout.LayoutParams(0, -2, 1));
        miniPlayButton = button("播放", this::togglePlayback); miniPlayer.addView(miniPlayButton); screen.addView(miniPlayer);
        LinearLayout nav = row(); nav.setPadding(dp(4), dp(4), dp(4), dp(5)); nav.setBackgroundColor(cardColor);
        for (String destination : new String[]{"音乐库", "导入", "统计", "设置"}) {
            Button button = button(destination, () -> {
                if (page.equals("编辑资料") && !saveEditor(false)) return;
                page = destination; reloadSongs(); render();
            });
            button.setTextSize(12 * textScale); button.setPadding(0, 0, 0, 0);
            if (page.equals(destination)||(page.equals("资料助手")&&destination.equals("导入"))) {button.setTextColor(accent);button.setTypeface(typeface,Typeface.BOLD);button.setBackground(rounded(dark?0x334E9270:0x176B967E,12));}
            nav.addView(button, new LinearLayout.LayoutParams(0, dp(48), 1));
        }
        if (!page.equals("播放")) screen.addView(nav); setContentView(root); root.requestApplyInsets(); updatePlayer();
    }

    private boolean libraryAll;
    private String collectionId = "";

    private List<JSONObject> librarySongs() {
        if (collectionId.isEmpty()) return songs;
        List<JSONObject> result = new ArrayList<>();
        try {
            JSONObject group = new MusicCollections(this).find(collectionId);
            if (group == null) return result;
            java.util.Set<String> hashes = new java.util.HashSet<>();
            JSONArray rows = group.getJSONArray("hashes");
            for (int i = 0; i < rows.length(); i++) hashes.add(rows.optString(i));
            for (JSONObject song : songs) if (hashes.contains(song.optString("hash"))) result.add(song);
        } catch (Exception e) { error("无法读取分组", e); }
        return result;
    }
    private void renderLibrary() {
        if (!libraryAll && collectionId.isEmpty()) {
            heading("音乐库", songs.size() + " 首歌曲 · 本地收藏");
            LinearLayout overview = card();
            overview.addView(label("全部音乐", 21, foreground));
            overview.addView(button("查看全部 · " + songs.size() + " 首", () -> { libraryAll = true; render(); }));
            pair(overview, "新建歌单", () -> editCollection(null, "playlist"), "新建专辑", () -> editCollection(null, "album"));
            String last = new PlaybackResume(this).last(); JSONObject recent = song(last);
            if (recent != null) {
                LinearLayout resume = card(); resume.addView(label("上次播放", 13, secondary));
                resume.addView(label(recent.optString("title"), 18, foreground));
                long position = new PlaybackResume(this).position(last, recent.optLong("durationMs"));
                resume.addView(button("继续播放 · " + mixTime(position), () -> playSong(recent)));
            }
            try {
                JSONArray groups = new MusicCollections(this).all();
                body.addView(label("歌单与专辑", 20, foreground));
                if (groups.length() == 0) body.addView(text("新建分组后，从音乐库选择要加入的歌曲。"));
                for (int i = 0; i < groups.length(); i++) {
                    JSONObject group = groups.getJSONObject(i);
                    LinearLayout item = card();
                    item.addView(label(group.optString("name"), 19, foreground));
                    item.addView(label((group.optString("kind").equals("album") ? "专辑" : "歌单") + " · " + group.getJSONArray("hashes").length() + " 首", 13, secondary));
                    item.addView(button("打开", () -> { collectionId = group.optString("id"); render(); }));
                }
            } catch (Exception e) { error("无法读取歌单", e); }
            if (songs.isEmpty()) body.addView(button("导入第一首音乐", () -> { page = "导入"; render(); }));
            return;
        }
        String title = "全部音乐";
        JSONObject current = null;
        try { if (!collectionId.isEmpty()) current = new MusicCollections(this).find(collectionId); } catch (Exception e) { error("无法读取分组", e); }
        if (current != null) title = current.optString("name");
        heading(title, librarySongs().size() + " 首歌曲");
        LinearLayout actions = card();
        actions.addView(button("返回音乐库", () -> { libraryAll = false; collectionId = ""; render(); }));
        if (current != null) {
            JSONObject group = current;
            pair(actions, "添加／移除歌曲", () -> chooseCollectionSongs(group), "修改名称", () -> editCollection(group, group.optString("kind")));
            actions.addView(button("删除分组", () -> dialog().setTitle("删除分组？").setMessage("只删除此分组，音乐文件与歌曲资料保留。")
                .setPositiveButton("删除", (d,w) -> { try { new MusicCollections(this).remove(group.optString("id")); collectionId="";libraryAll=false;render(); } catch(Exception e){error("无法删除分组",e);} }).setNegativeButton("取消",null).show()));
        }
        EditText search = input("搜索歌名、艺术家或专辑", ""); body.addView(search); gap(body, 12);
        LinearLayout list = vertical(); body.addView(list); renderSongRows(list, "");
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { renderSongRows(list, s.toString()); }
            @Override public void afterTextChanged(android.text.Editable value) { }
        });
    }
    private void editCollection(JSONObject group, String kind) {
        EditText name = input("分组名称", group == null ? "" : group.optString("name"));
        android.app.AlertDialog popup = dialog().setTitle(group == null ? (kind.equals("album")?"新建专辑":"新建歌单") : "修改名称").setView(name)
            .setPositiveButton("保存",null).setNegativeButton("取消",null).create();
        popup.setOnShowListener(d -> popup.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try { String id = new MusicCollections(this).save(group==null?null:group.optString("id"),name.getText().toString(),kind,group==null?new JSONArray():group.getJSONArray("hashes"));
                popup.dismiss(); collectionId=id;libraryAll=false;render();
            } catch(Exception e){name.setError(e.getMessage());}
        })); popup.show();
    }
    private void chooseCollectionSongs(JSONObject group) {
        String[] titles = new String[songs.size()]; boolean[] chosen = new boolean[songs.size()];
        java.util.Set<String> existing = new java.util.HashSet<>();JSONArray hashes=group.optJSONArray("hashes");
        if(hashes!=null)for(int i=0;i<hashes.length();i++)existing.add(hashes.optString(i));
        List<JSONObject> options = new ArrayList<>(songs);
        for(int i=0;i<options.size();i++){JSONObject row=options.get(i);titles[i]=row.optString("title")+" · "+row.optString("artist");chosen[i]=existing.contains(row.optString("hash"));}
        dialog().setTitle("选择分组歌曲").setMultiChoiceItems(titles,chosen,(d,i,checked)->chosen[i]=checked)
            .setPositiveButton("保存",(d,w)->{try{JSONArray selected=new JSONArray();for(int i=0;i<options.size();i++)if(chosen[i])selected.put(options.get(i).optString("hash"));
                new MusicCollections(this).save(group.getString("id"),group.getString("name"),group.getString("kind"),selected);render();
            }catch(Exception e){error("分组保存失败",e);}}).setNegativeButton("取消",null).show();
    }
    private void renderSongRows(LinearLayout list, String query) {
        list.removeAllViews(); String filter = query.toLowerCase(java.util.Locale.ROOT).trim();
        for (JSONObject item : librarySongs()) {
            String title = item.optString("title"), artist = item.optString("artist");
            if (!(title + " " + artist + " " + item.optString("album")).toLowerCase(java.util.Locale.ROOT).contains(filter)) continue;
            LinearLayout row = row(); row.setPadding(dp(10), dp(10), dp(10), dp(10)); row.setBackground(rounded(cardColor, 14));
            ImageView cover = cover(item, 56); row.addView(cover, new LinearLayout.LayoutParams(dp(56), dp(56)));
            LinearLayout details = vertical(); details.setPadding(dp(12), 0, dp(6), 0);
            TextView titleView = label(title, 16, foreground); titleView.setMaxLines(2); details.addView(titleView);
            details.addView(label(artist + " · " + time(item.optLong("durationMs")), 12, secondary));
            row.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
            Button more=button("···",()->dialog().setTitle(title).setItems(new String[]{"编辑资料","分享音乐","删除歌曲"},(d,which)->{if(which==0){selectedId=item.optString("id");page="编辑资料";render();}else if(which==1)confirmShareMusic(item);else confirmDeleteSong(item);}).show());
            more.setContentDescription(title+" · 更多操作");row.addView(more);
            row.setOnClickListener(v -> playSong(item)); cover.setOnClickListener(v -> playSong(item)); details.setOnClickListener(v -> playSong(item));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2); params.bottomMargin = dp(9); list.addView(row, params);
        }
    }
    private void confirmDeleteSong(JSONObject item) {
        String id=item.optString("id");
        dialog().setTitle("删除歌曲？").setMessage("「"+item.optString("title")+"」\n\n将删除 AV7 内保存的音频、歌曲资料和收听记录，并从歌单、专辑及播放队列移除。手机相册、下载目录和导入前的原文件保留。删除后可重新导入，原资料需从备份恢复。")
            .setNegativeButton("取消",null).setPositiveButton("删除歌曲",(d,w)->{
                background("删除歌曲…",()->{
                    boolean clean=store.remove(id);new MusicCollections(this).removeHash(item.optString("hash"));new PlaybackResume(this).remove(id);return clean;
                },clean->{
                    if(controller!=null)for(int i=controller.getMediaItemCount()-1;i>=0;i--)if(id.equals(controller.getMediaItemAt(i).mediaId))controller.removeMediaItem(i);
                    if(selectedId.equals(id))selectedId="";if(assistantSongId.equals(id))assistantSongId="";
                    reloadSongs();page="音乐库";render();toast(clean?"歌曲已删除":"歌曲已移除，部分应用内文件未能清理");
                });
            }).show();
    }
    private ImageView cover(JSONObject item, int size) {
        ImageView image = new ImageView(this); image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setBackground(rounded(accent, 14)); image.setContentDescription(item.optString("title") + " 封面");
        String name = item.optString("cover");
        if (!name.isEmpty()) try {
            BitmapFactory.Options options = new BitmapFactory.Options(); options.inSampleSize = size < 100 ? 4 : 1;
            Bitmap bitmap = BitmapFactory.decodeFile(store.file(name).getPath(), options); if (bitmap != null) image.setImageBitmap(bitmap);
        } catch (Exception ignored) { }
        if (image.getDrawable() == null) {
            image.setImageResource(android.R.drawable.ic_media_play); image.setImageTintList(android.content.res.ColorStateList.valueOf(dark ? foreground : Color.WHITE));
            image.setPadding(dp(size / 4f), dp(size / 4f), dp(size / 4f), dp(size / 4f));
        }
        image.setClipToOutline(true); return image;
    }
    private MediaItem mediaItem(JSONObject song) throws Exception {
        MediaMetadata.Builder metadata = new MediaMetadata.Builder().setTitle(song.optString("title"))
                .setArtist(song.optString("artist")).setAlbumTitle(song.optString("album"));
        if (!song.optString("cover").isEmpty()) metadata.setArtworkUri(Uri.fromFile(store.file(song.optString("cover"))));
        return new MediaItem.Builder().setMediaId(song.optString("id")).setUri(Uri.fromFile(store.file(song.getString("file"))))
                .setMediaMetadata(metadata.build()).build();
    }
    private void playSong(JSONObject song) {
        if (controller == null) { toast("播放器正在连接，请稍后再试"); return; }
        try {
            selectedId = song.optString("id");
            if (controller.getCurrentMediaItem() == null || !controller.getCurrentMediaItem().mediaId.equals(selectedId)) {
                List<MediaItem> queue = new ArrayList<>(); int start = 0;
                for (JSONObject item : (page.equals("音乐库") && !collectionId.isEmpty() ? librarySongs() : songs)) { if (item.optString("id").equals(selectedId)) start = queue.size(); queue.add(mediaItem(item)); }
                controller.setMediaItems(queue, start, new PlaybackResume(this).position(selectedId, song.optLong("durationMs"))); controller.prepare();
            }
            controller.play(); page = "播放"; render();
        } catch (Exception e) { error("无法播放", e); }
    }
    private void togglePlayback() {
        if (controller == null) { toast("播放器正在连接"); return; }
        if (controller.isPlaying()) controller.pause(); else {
            if (controller.getCurrentMediaItem() == null) {
                JSONObject selected = song(selectedId); if (selected != null) playSong(selected); else if (!songs.isEmpty()) playSong(songs.get(0)); return;
            }
            controller.play();
        }
        updatePlayer();
    }
    private void refreshMetadata(String id) {
        reloadSongs(); JSONObject item = song(id);
        if (controller == null || item == null) return;
        try {
            for (int i = 0; i < controller.getMediaItemCount(); i++)
                if (controller.getMediaItemAt(i).mediaId.equals(id)) controller.replaceMediaItem(i, mediaItem(item));
        } catch (Exception e) { error("播放资料更新失败", e); }
    }
    private Button playerControl(String text, String description, Runnable action) {
        Button b=button(text,action); b.setContentDescription(description);
        b.setBackgroundTintList(null); b.setBackground(rounded(Color.TRANSPARENT,24));
        b.setPadding(0,0,0,0); return b;
    }
    private void renderPlayer() {
        JSONObject song = activeSong();
        if (song == null) { heading("播放", "从音乐库选择一首歌曲"); return; }
        selectedId = song.optString("id");
        LinearLayout top=row();
        top.addView(playerControl("⌄","返回音乐库",()->{page="音乐库";render();}),new LinearLayout.LayoutParams(dp(44),dp(44)));
        Button coverTab=playerControl("封面","封面页",()->{lyricsPage=false;render();}); coverTab.setTextColor(lyricsPage?secondary:accent);
        top.addView(coverTab,new LinearLayout.LayoutParams(0,dp(44),1));
        Button lyricTab=playerControl("歌词","歌词页",()->{lyricsPage=true;render();}); lyricTab.setTextColor(lyricsPage?accent:secondary);
        top.addView(lyricTab,new LinearLayout.LayoutParams(0,dp(44),1));
        top.addView(playerControl("···","编辑资料",()->{page="编辑资料";render();}),new LinearLayout.LayoutParams(dp(44),dp(44))); body.addView(top);
        LinearLayout content=vertical(); body.addView(content,new LinearLayout.LayoutParams(-1,0,1));
        if(!lyricsPage) {
            FrameLayout artSpace=new FrameLayout(this); content.addView(artSpace,new LinearLayout.LayoutParams(-1,0,1));
            ImageView artwork=cover(song,320); FrameLayout.LayoutParams ap=new FrameLayout.LayoutParams(dp(230),dp(230),Gravity.CENTER);
            artSpace.addView(artwork,ap);
            artSpace.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{int side=Math.max(1,Math.min(r-l,b-t-dp(16))); ViewGroup.LayoutParams size=artwork.getLayoutParams(); if(size.width!=side){size.width=side;size.height=side;artwork.setLayoutParams(size);}});
        }
        TextView title=label(song.optString("title"),24,foreground); title.setMaxLines(2); title.setEllipsize(android.text.TextUtils.TruncateAt.END); content.addView(title);
        TextView artist=label(song.optString("artist")+(song.optString("album").isEmpty()?"":" · "+song.optString("album")),14,secondary);artist.setMaxLines(1);artist.setEllipsize(android.text.TextUtils.TruncateAt.END);content.addView(artist);
        currentLyrics=Lrc.parse(song.optString("lyrics"));
        if(lyricsPage) {
            lyricScroll=new ScrollView(this); LinearLayout lines=vertical(); lines.setPadding(0,dp(20),0,dp(30)); lyricScroll.addView(lines);content.addView(lyricScroll,new LinearLayout.LayoutParams(-1,0,1));
            if(song.optString("lyrics").trim().isEmpty()) {
                lines.addView(label(song.optString("lyricsStatus","尚未添加歌词。"),18,secondary));
                lyricActions(lines, song);
            } else if(currentLyrics.lines.isEmpty()) lines.addView(label(song.optString("lyrics"),preferences.getFloat("lyricSize",22f),foreground));
            else renderTimedLyrics(song,lines);
            if(currentLyrics.lines.isEmpty()) {
                JSONArray chapters=song.optJSONArray("mixTracks");
                if(chapters!=null){lines.addView(label("曲目时间标记（尚非同步歌词）",14,secondary));for(int i=0;i<chapters.length();i++)addLyricChapter(lines,chapters.optJSONObject(i));}
            }
            if(!song.optString("lyrics").trim().isEmpty()) lyricActions(lines, song);
            if(!song.optString("transcriptUrl").isEmpty())lines.addView(button("查看 YouTube 字幕记录",()->openUrl(song.optString("transcriptUrl"))));
            if(!currentLyrics.lines.isEmpty()) lines.addView(button("歌词时间偏移",()->lyricOffset(song)));
        }
        LinearLayout tools=row();tools.addView(playerControl("播放模式","播放模式",this::playMode),new LinearLayout.LayoutParams(0,dp(44),1));
        tools.addView(playerControl("资料","歌曲与艺术家资料",()->artistInfo(song)),new LinearLayout.LayoutParams(0,dp(44),1));
        tools.addView(playerControl("曲目表","混音曲目表",()->showChapters(song)),new LinearLayout.LayoutParams(0,dp(44),1)); body.addView(tools);
        chapterLabel=label("",12,secondary);chapterLabel.setMaxLines(1);chapterLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);body.addView(chapterLabel);
        ChapterSeekBar seek=new ChapterSeekBar(this);position=seek;position.setMax(1000); position.setContentDescription("播放进度，竖线为曲目开始时间");
        position.setProgressTintList(android.content.res.ColorStateList.valueOf(accent)); position.setThumbTintList(android.content.res.ColorStateList.valueOf(accent));
        seek.setChapters(song.optJSONArray("mixTracks"),song.optLong("durationMs"),accent);body.addView(position,new LinearLayout.LayoutParams(-1,dp(44)));
        seek.setOnChapter(start->{if(controller!=null)controller.seekTo(start);seeking=false;updatePlayer();});
        position.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar b){seeking=true;}
            public void onProgressChanged(SeekBar b,int v,boolean user){if(user && timeLabel!=null)timeLabel.setText(time(song.optLong("durationMs")*v/1000)+" / "+time(song.optLong("durationMs")));}
            public void onStopTrackingTouch(SeekBar b){if(controller!=null && controller.getDuration()>0)controller.seekTo(controller.getDuration()*b.getProgress()/1000);seeking=false;}
        });
        timeLabel=label("",12,secondary);body.addView(timeLabel);
        LinearLayout controls=row();
        controls.addView(playerControl("−15","后退15秒",()->{if(controller!=null)controller.seekTo(Math.max(0,controller.getCurrentPosition()-15000));}),new LinearLayout.LayoutParams(0,dp(56),1));
        controls.addView(playerControl("|◀","上一首",()->{if(controller!=null)controller.seekToPreviousMediaItem();}),new LinearLayout.LayoutParams(0,dp(56),1));
        playButton=playerControl("▶","播放",this::togglePlayback);playButton.setTextSize(28);playButton.setBackground(rounded(cardColor,40));controls.addView(playButton,new LinearLayout.LayoutParams(dp(68),dp(68)));
        controls.addView(playerControl("▶|","下一首",()->PlaybackNavigation.next(controller)),new LinearLayout.LayoutParams(0,dp(56),1));
        controls.addView(playerControl("+15","前进15秒",()->{if(controller!=null)controller.seekTo(Math.min(Math.max(0,controller.getDuration()),controller.getCurrentPosition()+15000));}),new LinearLayout.LayoutParams(0,dp(56),1));body.addView(controls);
    }
    private void addLyricChapter(LinearLayout lines,JSONObject chapter) {
        if(chapter==null||chapter.optLong("startMs",-1)<0)return;
        long start=chapter.optLong("startMs");
        TextView title=label(mixTime(start)+" · "+chapter.optString("title"),16,accent);
        title.setTypeface(typeface,Typeface.BOLD);title.setPadding(dp(8),dp(20),dp(8),dp(12));
        title.setBackground(rounded(cardColor,10));title.setContentDescription("曲目 "+chapter.optString("title")+"，点击跳转到 "+mixTime(start));
        title.setOnClickListener(v->{if(controller!=null){controller.seekTo(start);updatePlayer();}});lines.addView(title);
    }
    private void renderTimedLyrics(JSONObject song,LinearLayout lines) {
        JSONArray chapters=song.optJSONArray("mixTracks");int chapterIndex=0;
        long delay=song.optLong("lyricOffsetMs"),duration=song.optLong("durationMs");
        lines.addView(label("点击歌词跳转到对应时间",12,secondary));
        if(chapters==null||chapters.length()==0)lines.addView(label(song.optString("title"),16,accent));
        for(Lrc.Line line:currentLyrics.lines){
            long target=Lrc.seekTime(line.timeMs,delay,duration);
            while(chapters!=null&&chapterIndex<chapters.length()){
                JSONObject chapter=chapters.optJSONObject(chapterIndex);
                if(chapter==null||chapter.optLong("startMs",-1)<0){chapterIndex++;continue;}
                if(chapter.optLong("startMs")>target)break;
                addLyricChapter(lines,chapter);chapterIndex++;
            }
            TextView lineView=label(line.text,preferences.getFloat("lyricSize",22f),secondary);lineView.setPadding(0,dp(16),0,dp(16));
            lineView.setContentDescription(line.text+"，点击跳转到 "+mixTime(target));
            lineView.setOnClickListener(v->{if(controller!=null){controller.seekTo(target);updatePlayer();}});
            lines.addView(lineView);lyricViews.add(lineView);
        }
        while(chapters!=null&&chapterIndex<chapters.length())addLyricChapter(lines,chapters.optJSONObject(chapterIndex++));
    }
    private void showChapters(JSONObject song) {
        if(song.optJSONArray("mixTracks")==null){toast("此歌曲尚无曲目时间点");return;}
        LinearLayout original=body;LinearLayout contents=vertical();body=contents;renderMixTracks(song);body=original;
        ScrollView scroll=new ScrollView(this);scroll.addView(contents);dialog().setTitle("混音曲目表").setView(scroll).setPositiveButton("关闭",null).show();
    }
    private void editChapter(JSONObject song,int index) {
        JSONArray tracks=song.optJSONArray("mixTracks");if(tracks==null)return;JSONObject track=tracks.optJSONObject(index);if(track==null)return;
        LinearLayout form=vertical();form.setPadding(dp(20),dp(8),dp(20),dp(8));
        form.addView(text(track.optString("title")));EditText value=input("分:秒，例如 49:11",mixTime(track.optLong("startMs")));form.addView(value);
        form.addView(button("使用当前播放位置",()->{if(controller!=null && controller.getCurrentMediaItem()!=null && song.optString("id").equals(controller.getCurrentMediaItem().mediaId)) value.setText(mixTime(controller.getCurrentPosition()));else toast("请先播放这份混音");}));
        AlertDialog dialog=dialog().setTitle("调整曲目开始时间").setView(form).setPositiveButton("保存",null).setNegativeButton("取消",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try {
                String raw=value.getText().toString().trim();if(!raw.matches("[0-9]{1,3}:[0-5][0-9]")){value.setError("请输入分:秒");return;}
                String[] parts=raw.split(":");long start=(Long.parseLong(parts[0])*60+Long.parseLong(parts[1]))*1000;
                long duration=song.optLong("durationMs");long before=index>0?tracks.getJSONObject(index-1).optLong("startMs",-1):-1;
                long after=index+1<tracks.length()?tracks.getJSONObject(index+1).optLong("startMs",duration):duration;
                if(start<0||start>=duration||start<=before||start>=after){value.setError("时间须在前后曲目之间，且不超过总时长");return;}
                JSONArray edited=new JSONArray(tracks.toString());edited.getJSONObject(index).put("startMs",start).put("endMs",after).put("timingStatus","手动调整");
                if(index>0)edited.getJSONObject(index-1).put("endMs",start);
                store.patch(song.optString("id"),new JSONObject().put("mixTracks",edited).put("mixTracksEdited",true));reloadSongs();dialog.dismiss();render();toast("时间点已保存");
            }catch(Exception e){error("时间点保存失败",e);}
        }));dialog.show();
    }
    private void renderMixTracks(JSONObject song) {
        JSONArray tracks = song.optJSONArray("mixTracks");
        if (tracks == null || tracks.length() == 0) return;
        LinearLayout panel = card(); panel.addView(label("混音曲目表", 18, foreground));
        if (!song.optString("mixSummary").isEmpty()) panel.addView(label(song.optString("mixSummary"), 13, secondary));
        panel.addView(label(song.optString("mixTimingNote", "交接时可能同时播放多首歌曲。"), 13, secondary));
        LinearLayout list = vertical();
        for (int i = 0; i < tracks.length(); i++) {
            JSONObject track = tracks.optJSONObject(i); if (track == null) continue;
            long start = track.optLong("startMs", -1), end = track.optLong("endMs", -1);
            String times = start < 0 ? "时间待核对" : mixTime(start) + " — " + (end < 0 ? "结束待核对" : mixTime(end));
            String line = String.format(java.util.Locale.ROOT, "%02d  %s", i + 1, track.optString("title"));
            TextView title = label(line, 15, foreground); list.addView(title);
            String details = track.optString("artist") + "\n" + times;
            if (!track.optString("version").isEmpty()) details += "\n" + track.optString("version");
            if (!track.optString("timingStatus").isEmpty()) details += " · " + track.optString("timingStatus");
            list.addView(label(details, 12, secondary));
            if (start >= 0) list.addView(button("跳转到 " + mixTime(start), () -> {
                if (controller == null) return;
                if (controller.getCurrentMediaItem() == null || !song.optString("id").equals(controller.getCurrentMediaItem().mediaId)) {
                    playSong(song);
                }
                controller.seekTo(start);
            }));
            gap(list, 12);
        }
        panel.addView(list, new LinearLayout.LayoutParams(-1, -2));
        if (!song.optString("mixSource").isEmpty()) panel.addView(button("曲目表来源", () -> openUrl(song.optString("mixSource"))));
    }
    private String mixTime(long ms) {
        long seconds = ms / 1000;
        return String.format(java.util.Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
    }
    private void lyricActions(LinearLayout parent, JSONObject item) {
        String id = item.optString("id");
        pair(parent, "粘贴文本", () -> editLyrics(id, item.optString("lyrics")),
                "导入文件", () -> {
                    if (!saveEditor(false)) return;
                    imageSongId = id;
                    pick(LYRICS, new String[]{"*/*"});
                });
        parent.addView(label("支持 TXT 和 LRC 文件，也可以直接输入或修改歌词。", 13, secondary));
    }
    private void editLyrics(String id, String initial) {
        JSONObject item = song(id);
        if (item == null) { toast("歌曲不存在"); return; }
        LinearLayout form = vertical();
        form.setPadding(dp(18), dp(6), dp(18), 0);
        TextView name = label(item.optString("title"), 16, foreground);
        name.setMaxLines(2);
        form.addView(name);
        form.addView(label("普通歌词可上下滑动。每行以 [00:12.34] 这样的时间开头时，可同步滚动和点击跳转。", 13, secondary));
        EditText lyrics = input("在此输入或粘贴多行歌词", "");
        lyrics.setSingleLine(false);
        lyrics.setFilters(new android.text.InputFilter[0]);
        lyrics.setGravity(Gravity.TOP | Gravity.START);
        lyrics.setMinLines(4);
        lyrics.setMaxLines(10);
        lyrics.setText(initial);
        form.addView(lyrics);
        AlertDialog popup = dialog().setTitle("编辑歌词").setView(form)
                .setNeutralButton("粘贴替换", null).setNegativeButton("取消", null)
                .setPositiveButton("保存", null).create();
        popup.show();
        popup.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            android.content.ClipboardManager clipboard = getSystemService(android.content.ClipboardManager.class);
            try {
                android.content.ClipData clip = clipboard == null ? null : clipboard.getPrimaryClip();
                CharSequence value = clip == null || clip.getItemCount() == 0 ? null : clip.getItemAt(0).getText();
                if (value == null) { toast("请先复制歌词文本"); return; }
                lyrics.setText(LyricText.normalize(value.toString()));
                lyrics.setSelection(0);
                lyrics.setError(null);
            } catch (IllegalArgumentException e) { lyrics.setError(e.getMessage()); }
            catch (SecurityException e) { toast("请长按文本框，选择粘贴"); }
        });
        popup.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                String value = LyricText.normalize(lyrics.getText().toString());
                if (busy) { toast("请等待当前操作完成"); return; }
                if (id.equals(selectedId) && !saveEditor(false)) return;
                store.patch(id, new JSONObject().put("lyrics", value));
                popup.dismiss();
                reloadSongs();
                render();
                toast("歌词已保存");
            } catch (IllegalArgumentException e) { lyrics.setError(e.getMessage()); }
            catch (Exception e) { error("歌词保存失败", e); }
        });
    }
    private void lyricOffset(JSONObject song) {
        EditText value = input("毫秒，正值延后显示", Long.toString(song.optLong("lyricOffsetMs"))); value.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
        dialog().setTitle("歌词时间偏移").setView(value).setPositiveButton("保存", (d, w) -> {
            try { long delay = Long.parseLong(value.getText().toString().trim()); store.patch(song.optString("id"), new JSONObject().put("lyricOffsetMs", delay)); reloadSongs(); render(); }
            catch (Exception e) { error("偏移值无效", e); }
        }).setNegativeButton("取消", null).show();
    }
    private void playMode() {
        if (controller == null) return;
        dialog().setTitle("播放模式").setItems(new String[]{"顺序播放", "列表循环", "单曲循环", "随机播放"}, (d, which) -> {
            controller.setShuffleModeEnabled(which == 3);
            controller.setRepeatMode(which == 2 ? Player.REPEAT_MODE_ONE : which == 1 || which == 3 ? Player.REPEAT_MODE_ALL : Player.REPEAT_MODE_OFF);
        }).show();
    }
    private void updatePlayer() {
        if (miniPlayer == null) return; JSONObject song = activeSong();
        miniPlayer.setVisibility(song != null && !page.equals("播放") ? View.VISIBLE : View.GONE);
        if (song == null) return;
        miniTitle.setText(song.optString("title") + "\n" + song.optString("artist"));
        boolean playing = controller != null && controller.isPlaying(); miniPlayButton.setText(playing ? "暂停" : "播放");
        if (playButton != null) { playButton.setText(playing ? "Ⅱ" : "▶"); playButton.setContentDescription(playing ? "暂停" : "播放"); }
        if (controller == null) return;
        long duration = controller.getDuration(), now = controller.getCurrentPosition();
        if (duration < 0) duration = song.optLong("durationMs");
        if (position != null && !seeking) position.setProgress(duration > 0 ? (int) (now * 1000 / duration) : 0);
        if (timeLabel != null) timeLabel.setText(time(now) + " / " + time(duration));
        if (chapterLabel != null) {
            JSONArray tracks=song.optJSONArray("mixTracks"); String title="";
            if(tracks!=null) for(int i=0;i<tracks.length();i++) { JSONObject t=tracks.optJSONObject(i); if(t!=null && t.optLong("startMs",-1)>=0 && t.optLong("startMs")<=now) title=t.optString("title"); }
            chapterLabel.setText(title.isEmpty() ? "" : "当前曲目 · " + title);
        }
        if (!lyricViews.isEmpty()) {
            int next = currentLyrics.indexAt(now, song.optLong("lyricOffsetMs"));
            if (next != activeLyric) {
                if (activeLyric >= 0 && activeLyric < lyricViews.size()) lyricViews.get(activeLyric).setTextColor(secondary);
                activeLyric = next;
                if (next >= 0 && next < lyricViews.size()) {
                    TextView line = lyricViews.get(next); line.setTextColor(accent);
                    if (lyricScroll != null) lyricScroll.smoothScrollTo(0, Math.max(0, line.getTop() - dp(80)));
                }
            }
        }
    }
    private static String time(long milliseconds) {
        long seconds = Math.max(0, milliseconds / 1000); return String.format(java.util.Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    private void renderImport() {
        heading("导入音乐", "链接或文件，保存到本地音乐库");
        LinearLayout assistant=card();section(assistant,"01","从链接导入","SoundCloud · YouTube · B 站");
        AiConfiguration ai=new AiConfiguration(this);EditText source=input("粘贴 SoundCloud、YouTube 或 B 站链接",ai.source());assistant.addView(source);
        gap(assistant,8);assistant.addView(primary("解析链接并导入",()->startLinkImport(source.getText().toString())));
        assistant.addView(label("先查看曲名、时长和预计流量，确认后下载。自动识别平台，支持网页链接与分享文本。",12,secondary));
        assistant.addView(button("YouTube 登录与验证",this::showYoutubeLogin));
        LinearLayout files = card();section(files,"02","从文件导入","音频直接保存 · 视频提取音轨");
        files.addView(label("从手机文件或下载目录选择，原文件仍保留。",13,secondary));
        files.addView(button("选择音频或视频", () -> pick(IMPORT_MEDIA, new String[]{"*/*"})));
        LinearLayout research=card();section(research,"03","导入曲目表","粘贴时间与歌名，生成混音时间线");
        research.addView(label("在其他聊天软件整理好曲目表，再复制到这里。无需 API。",13,secondary));research.addView(button("粘贴曲目表",this::showAiAssistant));
        LinearLayout tools=card();tools.addView(button("下载工具与更新",this::showDownloadTool));
        tools.addView(button("查看工具参考页",()->openUrl(AiConfiguration.TOOL_URL)));
        tools.addView(label("下载使用 AV7 当前网络，必要时开启 VPN。单个文件最大 2 GB；视频提取支持 AAC 音轨。封面、背景与时间点可在编辑资料中更换。",12,secondary));
    }
    private void renderStats() {
        reloadSongs(); heading("收听统计", "根据实际播放记录更新"); long duration = 0; int plays = 0;
        for (JSONObject song : songs) { duration += song.optLong("listeningMs"); plays += song.optInt("plays"); }
        LinearLayout summary = card(); summary.addView(label(String.format(java.util.Locale.ROOT, "%.1f 小时", duration / 3600000d), 30, accent));
        summary.addView(text("累计收听 · " + plays + " 次有效播放"));
        java.time.LocalDate today = java.time.LocalDate.now(); long todayMs=0,yesterdayMs=0,weekMs=0;
        for(JSONObject song:songs){JSONObject days=song.optJSONObject("listeningByDay");todayMs+=ListeningDays.sum(days,today,today);yesterdayMs+=ListeningDays.sum(days,today.minusDays(1),today.minusDays(1));weekMs+=ListeningDays.sum(days,today.minusDays(6),today);}
        LinearLayout daysCard=card(); daysCard.addView(label("今天 · " + listeningTime(todayMs),18,foreground));
        daysCard.addView(label("昨天 · " + listeningTime(yesterdayMs),18,foreground));
        daysCard.addView(label("近 7 天 · " + listeningTime(weekMs),18,foreground));
        daysCard.addView(label("每日统计从本次更新起记录；原有累计时长保留。",12,secondary));
        List<JSONObject> ranked = new ArrayList<>(songs); ranked.sort(Comparator.comparingLong((JSONObject value) -> value.optLong("listeningMs")).reversed());
        body.addView(label("常听歌曲", 20, foreground)); int count = 0;
        for (JSONObject song : ranked) if (song.optLong("listeningMs") > 0 && count++ < 10) {
            LinearLayout item = card(); item.addView(label(song.optString("title"), 17, foreground));
            item.addView(label(song.optString("artist") + " · " + song.optInt("plays") + " 次 · " + time(song.optLong("listeningMs")), 13, secondary));
            item.setOnClickListener(v -> playSong(song));
        }
        if (count == 0) body.addView(text("开始播放后会记录收听数据。"));
    }
    private String listeningTime(long ms) { long seconds=ms/1000; return seconds/3600+" 小时 "+(seconds/60%60)+" 分 "+(seconds%60)+" 秒"; }
    private EditText input(String hint, String value) {
        EditText field = new EditText(this); field.setHint(hint); field.setText(value); field.setTextColor(foreground);
        field.setHintTextColor(secondary); field.setTypeface(typeface); field.setTextSize(16 * textScale);field.setBackgroundTintList(android.content.res.ColorStateList.valueOf(accent));
        field.setSingleLine(true); field.setPadding(dp(10), dp(12), dp(10), dp(12)); return field;
    }
    private void renderEditor() {
        JSONObject song = song(selectedId); if (song == null) { heading("编辑资料", "歌曲不存在"); return; }
        heading("编辑资料", "封面与背景可以随时更换");
        LinearLayout fields = card(); fields.addView(label("歌曲信息", 18, foreground));
        editTitle = input("歌名", song.optString("title")); editArtist = input("艺术家", song.optString("artist")); editAlbum = input("专辑", song.optString("album"));
        fields.addView(text("歌名")); fields.addView(editTitle); fields.addView(text("艺术家")); fields.addView(editArtist); fields.addView(text("专辑")); fields.addView(editAlbum);
        fields.addView(button("保存资料", () -> saveEditor(true)));
        fields.addView(button("删除歌曲", () -> confirmDeleteSong(song)));
        LinearLayout art = card(); art.addView(label("封面", 18, foreground));
        ImageView preview = cover(song, 110); art.addView(preview, new LinearLayout.LayoutParams(dp(110), dp(110)));
        pair(art, "更换封面", () -> pickSongImage(COVER), "恢复默认封面", () -> clearSongField("cover"));
        LinearLayout background = card(); background.addView(label("播放页背景", 18, foreground));
        background.addView(label(song.optString("background").isEmpty() ? "使用全局页面背景" : "已设置此歌曲的背景", 14, secondary));
        pair(background, "更换背景", () -> pickSongImage(SONG_BACKGROUND), "使用全局背景", () -> clearSongField("background"));
        LinearLayout lyricCard = card(); lyricCard.addView(label("歌词", 18, foreground));
        lyricActions(lyricCard, song);
        if (!song.optString("lyrics").isEmpty()) lyricCard.addView(button("清除歌词", () -> clearSongField("lyrics")));
        LinearLayout metadata = card(); metadata.addView(label("在线资料", 18, foreground));
        metadata.addView(text("按歌名和艺术家检索候选，确认后补充资料。艺术家信息可包含奖项和来源链接。"));
        pair(metadata, "搜索歌曲", () -> { if (saveEditor(false)) searchRecording(song(selectedId)); },
                "搜索艺术家", () -> { if (saveEditor(false)) searchArtist(song(selectedId)); });
        metadata.addView(button("查看已缓存资料", () -> { if (saveEditor(false)) artistInfo(song(selectedId)); }));
        metadata.addView(button("粘贴曲目表",()->{if(saveEditor(false)){assistantSongId=selectedId;showAiAssistant();}}));
        if(song.has("researchSources")) {
            metadata.addView(label("已保存的资料",16,foreground));metadata.addView(text(song.optString("notes")));
            JSONArray sources=song.optJSONArray("researchSources");if(sources!=null)for(int i=0;i<sources.length();i++){JSONObject entry=sources.optJSONObject(i);if(entry!=null){String url=entry.optString("url");metadata.addView(button("查看来源 · "+Uri.parse(url).getHost(),()->openUrl(url)));}}
            JSONArray candidates=song.optJSONArray("timelineCandidates");if(candidates!=null)for(int i=0;i<candidates.length();i++){JSONObject c=candidates.optJSONObject(i);if(c!=null)metadata.addView(text("待核对 · "+c.optString("title")+"\n"+c.optString("timingStatus")));}
        }
        metadata.addView(label("音频指纹识别需要另行配置服务账号，首版尚未接入。", 12, secondary));
        metadata.addView(button("手动添加曲目时间点",()->{if(saveEditor(false))addChapter(song(selectedId));}));
        JSONArray chapters=song.optJSONArray("mixTracks");
        if(chapters!=null && chapters.length()>0) {
            LinearLayout timings=card(); timings.addView(label("曲目时间点",18,foreground));
            timings.addView(text("调整开始时间；下一曲起点作为上一段结束。"));
            for(int i=0;i<chapters.length();i++) { final int index=i; JSONObject t=chapters.optJSONObject(i); if(t!=null) timings.addView(button(mixTime(t.optLong("startMs"))+" · "+t.optString("title"),()->{if(saveEditor(false)) editChapter(song(selectedId),index);})); }
        }
    }
    private void addChapter(JSONObject song) {
        LinearLayout form=vertical();form.setPadding(dp(20),dp(12),dp(20),dp(12));
        EditText title=input("曲名",""),artist=input("艺术家",""),start=input("分:秒，例如 38:54","00:00");form.addView(title);form.addView(artist);form.addView(start);
        AlertDialog modal=dialog().setTitle("添加曲目时间点").setView(form).setPositiveButton("保存",null).setNegativeButton("取消",null).create();
        modal.setOnShowListener(d->modal.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try{
                String raw=start.getText().toString().trim(),name=title.getText().toString().trim();
                if(name.isEmpty()){title.setError("请填写曲名");return;}if(!raw.matches("[0-9]{1,3}:[0-5][0-9]")){start.setError("请输入分:秒");return;}
                String[] parts=raw.split(":");long time=(Long.parseLong(parts[0])*60+Long.parseLong(parts[1]))*1000;
                JSONObject latest=store.find(song.getString("id"));JSONArray previous=latest.optJSONArray("mixTracks"),tracks=previous==null?new JSONArray():new JSONArray(previous.toString());
                tracks.put(new JSONObject().put("title",name).put("artist",artist.getText().toString().trim()).put("startMs",time).put("timingStatus","手动设置"));
                store.patch(song.getString("id"),new JSONObject().put("mixTracks",TimelineReview.validate(tracks,latest.optLong("durationMs"))).put("mixTracksEdited",true));
                reloadSongs();modal.dismiss();render();toast("时间点已添加");
            }catch(Exception e){start.setError("时间须在音频内，且不能与已有曲目重复");}
        }));modal.show();
    }
    private boolean saveEditor(boolean notify) {
        if (editTitle == null) return true;
        String title = editTitle.getText().toString().trim();
        if (title.isEmpty()) { editTitle.setError("请填写歌名"); return false; }
        try {
            String artist = editArtist.getText().toString().trim(); JSONObject previous = song(selectedId);
            JSONObject changes = new JSONObject().put("title", title).put("artist", artist).put("album", editAlbum.getText().toString().trim());
            if (previous != null && !previous.optString("title").equals(title)) changes.put("recordingMbid", "");
            if (previous != null && !previous.optString("artist").equals(artist)) changes.put("artistMbid", "").put("artistData", new JSONObject()).put("recordingMbid", "");
            store.patch(selectedId, changes);
            refreshMetadata(selectedId); if (notify) toast("资料已保存"); return true;
        } catch (Exception e) { error("保存失败", e); return false; }
    }
    private void pickSongImage(int request) { if (saveEditor(false)) { imageSongId = selectedId; pick(request, new String[]{"image/*"}); } }
    private void clearSongField(String field) {
        if (!saveEditor(false)) return;
        try { store.patch(selectedId, new JSONObject().put(field, "")); refreshMetadata(selectedId); render(); }
        catch (Exception e) { error("修改失败", e); }
    }

    private void choices(LinearLayout card, String title, String[] labels, String[] values, String key, String fallback) {
        card.addView(label(title, 15, foreground));
        String current = preferences.getString(key, fallback);
        String selected = labels[0]; for (int i = 0; i < values.length; i++) if (values[i].equals(current)) selected = labels[i];
        card.addView(button(selected, () -> dialog().setTitle(title).setItems(labels, (d, which) -> {
            preferences.edit().putString(key, values[which]).apply(); render();
        }).show()));
    }
    private void renderSettings() {
        heading("设置", "外观、音乐资料与备份");
        LinearLayout assistant=card();assistant.addView(label("曲目表与下载工具",20,foreground));
        assistant.addView(label("曲目表在手机本地识别，不调用 AI。",13,secondary));
        pair(assistant,"粘贴曲目表",this::showAiAssistant,"下载工具与更新",this::showDownloadTool);
        assistant.addView(button("已保存的 API 配置",this::showAiConfiguration));
        assistant.addView(button("YouTube 登录与验证",this::showYoutubeLogin));
        LinearLayout playback=card();playback.addView(label("播放",20,foreground));
        android.widget.Switch resumeToggle=new android.widget.Switch(this);resumeToggle.setText("记住每首歌曲的播放进度");resumeToggle.setTextColor(foreground);resumeToggle.setChecked(new PlaybackResume(this).enabled());
        resumeToggle.setOnCheckedChangeListener((button,checked)->new PlaybackResume(this).enabled(checked));playback.addView(resumeToggle);
        playback.addView(label("重新打开时恢复上次队列与进度，点击播放后继续。",13,secondary));
        LinearLayout appearance = card(); appearance.addView(label("外观", 20, foreground));
        choices(appearance, "页面模式", new String[]{"跟随系统", "浅色", "深色"}, new String[]{"system", "light", "dark"}, "theme", "system");
        choices(appearance, "字体", new String[]{"系统字体", "简洁黑体", "阅读宋体"}, new String[]{"system", "sans", "serif"}, "font", "system");
        choices(appearance, "主题颜色", new String[]{"绿色", "蓝色", "玫瑰色"}, new String[]{"forest", "ocean", "rose"}, "palette", "forest");
        appearance.addView(text("界面字号")); SeekBar size = new SeekBar(this); size.setMax(45); size.setProgress(Math.round((textScale - .85f) * 100)); appearance.addView(size);
        size.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { preferences.edit().putFloat("size", .85f + bar.getProgress() / 100f).apply(); render(); }
        });
        appearance.addView(text("歌词字号")); SeekBar lyrics = new SeekBar(this); lyrics.setMax(16); lyrics.setProgress(Math.round(preferences.getFloat("lyricSize", 18f) - 14)); appearance.addView(lyrics);
        lyrics.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { preferences.edit().putFloat("lyricSize", 14 + bar.getProgress()).apply(); }
        });
        LinearLayout background = card(); background.addView(label("全局页面背景", 18, foreground));
        background.addView(label("单曲背景优先用于该歌曲的播放页。其他页面使用全局背景。", 13, secondary));
        pair(background, "更换页面背景", () -> pick(GLOBAL_BACKGROUND, new String[]{"image/*"}), "恢复默认背景", () -> { preferences.edit().remove("globalBackground").apply(); render(); });
        LinearLayout online = card(); online.addView(label("在线资料 API", 18, foreground));
        online.addView(text("歌曲与艺术家资料使用 MusicBrainz，奖项使用 Wikidata。联网只在主动搜索时进行。"));
        online.addView(label("MusicBrainz 要求应用提供可联系的标识。请填写自己的邮箱或公开联系网址，不需要 API 密钥。搜索词和联系标识会发送到相应服务。", 13, secondary));
        EditText contact = input("邮箱或公开联系网址", preferences.getString("apiContact", "")); online.addView(contact);
        online.addView(button("保存 API 联系标识", () -> {
            String value = contact.getText().toString().trim();
            if (!value.isEmpty() && !(value.contains("@") || value.startsWith("https://"))) { contact.setError("请填写邮箱或 https 联系网址"); return; }
            preferences.edit().putString("apiContact", value).apply(); toast(value.isEmpty() ? "已清除联系标识" : "联系标识已保存");
        }));
        LinearLayout backups = card(); backups.addView(label("备份与恢复", 18, foreground));
        backups.addView(text("备份包含音乐文件、封面、背景、歌词、资料、收听统计和设置。恢复时合并音乐库，相同音频保留现有资料，外观使用备份中的设置。卸载 App 会删除内部数据，请先导出备份。"));
        pair(backups, "导出 ZIP 备份", this::createBackup, "恢复备份", () -> dialog().setTitle("恢复备份")
                .setMessage("恢复会合并音乐库，并跳过重复音频。相同音频保留现有资料；外观使用备份中的设置。")
                .setPositiveButton("选择备份", (d, w) -> pick(RESTORE_BACKUP, new String[]{"application/zip", "application/octet-stream"}))
                .setNegativeButton("取消", null).show());
        backups.addView(label("ZIP 包含音频，仅供本人备份、恢复和迁移；未经授权不要解压后向他人传播歌曲。",13,secondary));
        LinearLayout usage=card();usage.addView(label("使用说明",18,foreground));
        usage.addView(text("下载的音频仅限个人合法使用、收听；未经授权不得分享或传播。"));
        usage.addView(button("查看完整使用说明",this::showUsageNotice));
        LinearLayout sharing=card();sharing.addView(label("分享与更新",18,foreground));
        sharing.addView(text("把安装包作为文件发给安卓朋友，对方安装后拥有自己的空音乐库。音乐、登录文件和 API 密钥不会随安装包分享。"));
        pair(sharing,"分享 AV7 安装包",this::shareInstaller,"更新与保留数据",this::showUpdateGuide);
        String versionName="";
        try { versionName=getPackageManager().getPackageInfo(getPackageName(),0).versionName; } catch(Exception ignored) { }
        LinearLayout version = card(); version.addView(label("版本 " + versionName + " · 安卓测试版", 13, secondary));
        version.addView(button("恢复默认外观", () -> {
            preferences.edit().remove("theme").remove("font").remove("size").remove("lyricSize").remove("palette").remove("globalBackground").apply(); render();
        }));
    }

    private void showUsageNotice() {
        LinearLayout form=vertical();form.setPadding(dp(18),dp(8),dp(18),dp(8));form.addView(text(UsageNotice.TEXT));
        ScrollView scroll=new ScrollView(this);scroll.addView(form);
        dialog().setTitle("使用说明与责任提示").setView(scroll).setPositiveButton("知道了",null).show();
    }
    private void confirmShareMusic(JSONObject song) {
        if(busy){toast("请等待当前操作完成");return;}
        dialog().setTitle("分享音乐文件").setMessage("「"+song.optString("title")+"」\n\n将分享这首歌的音频文件，不包含 API 密钥、登录文件或其他歌曲。请仅分享本人创作或已获传播授权的音乐。接收方可保存、转发该文件。")
            .setPositiveButton("分享到微信",(d,w)->shareMusic(song.optString("id"),true))
            .setNeutralButton("其他分享方式",(d,w)->shareMusic(song.optString("id"),false)).setNegativeButton("取消",null).show();
    }
    private void shareMusic(String id,boolean wechat) {
        background("准备音乐分享…",()->MusicSharing.prepare(this,id),file->{
            try{
                Intent share=MusicSharing.intent(this,file);
                if(wechat){
                    Intent direct=new Intent(share).setPackage("com.tencent.mm");
                    if(direct.resolveActivity(getPackageManager())!=null){startActivity(Intent.createChooser(direct,"分享到微信"));return;}
                    toast("未找到可用的微信分享入口，请选择其他应用");
                }
                startActivity(Intent.createChooser(share,"分享音乐文件"));
            }catch(Exception e){error("无法分享音乐",e);}
        });
    }
    private void shareInstaller() {
        background("准备 AV7 安装包…",()->AppSharing.prepare(this),file->{
            try{startActivity(Intent.createChooser(AppSharing.intent(this,file),"分享 AV7 安装包"));}
            catch(Exception e){error("无法分享安装包",e);}
        });
    }
    private void showUpdateGuide() {
        dialog().setTitle("更新与保留数据").setMessage("分享给朋友：点“分享 AV7 安装包”，选择聊天或文件传输应用。对方把 APK 下载到安卓手机后打开安装；如系统询问，只允许此次使用的文件／聊天应用安装。\n\n更新前：建议先在“备份与恢复”导出 ZIP，保存到下载目录，并在电脑留一份。\n\n更新时：直接安装同一来源的新版 APK，选择更新／覆盖安装，保留原有音乐、资料、歌单、统计、设置及应用内登录配置。不要先卸载或清除应用数据。若系统提示签名冲突，请保留现有软件并联系开发者。\n\n换手机或重装：安装 AV7 后选择“恢复备份”。ZIP 包含音乐及资料、歌单、统计和外观；当前播放进度、API 密钥和 YouTube 登录文件需另行设置。")
            .setPositiveButton("导出备份",(d,w)->createBackup()).setNegativeButton("关闭",null).show();
    }
    private java.util.function.Consumer<String> importProgress() {
        return message->main.post(()->{if(!isDestroyed())taskState(message);});
    }
    private void startLinkImport(String value) {
        final String url;
        try{url=LinkAudioTool.validate(value);new AiConfiguration(this).source(url);}
        catch(Exception e){toast(e.getMessage()==null?"链接无法识别，请重新复制曲目或视频分享链接":e.getMessage());return;}
        background("解析链接与音轨…",()->new LinkAudioTool(this).inspect(url),info->{
            long size=info.optLong("filesize",info.optLong("filesize_approx",0));
            String amount=size>0?String.format(java.util.Locale.ROOT,"预计下载 %.1f MB",size/1048576d):"来源未提供文件大小；下载会使用当前网络流量";
            String details=info.optString("title")+"\n"+info.optString("artist",info.optString("uploader"))+"\n时长 "+mixTime(Math.round(info.optDouble("duration")*1000))+"\n"+amount+"\n工具："+info.optString("tool")+"\n下载成功后导入本地；曲目表可随后粘贴导入。";
            dialog().setTitle("下载音轨").setMessage(details+"\n\n仅限个人合法使用、收听；未经授权不得分享或传播。完整说明见设置。") .setPositiveButton("下载并导入",(d,w)->
                background("下载音轨…",()->new LinkAudioTool(this).download(info,importProgress()),item->{
                    reloadSongs();selectedId=item.optString("id");page="编辑资料";render();
                    toast("音轨已在音乐库，可粘贴曲目表或手动编辑资料");
                })).setNegativeButton("取消",null).show();
        });
    }
    private void showDownloadTool() {
        dialog().setTitle("音轨下载工具").setMessage("SoundCloud 与 YouTube 使用内置 yt-dlp 安卓运行库；B 站使用公开播放接口与备用音轨地址。下载结果复制进 AV7 私有音乐库；封面和背景可继续手动更换。\n\n网站变更后可能需要更新 yt-dlp。更新会从项目官方发布源下载程序，产生额外流量。参考工具网页仍保留为链接。YouTube 支持单个视频；B 站支持 BV/av 与短链接，有分 P 时可在链接中用 ?p=2 指定，未指定则导入当前/第一 P。需要登录或付费授权的内容会提示。")
            .setPositiveButton("更新 yt-dlp",(d,w)->background("更新下载工具…",()->{
                com.yausername.youtubedl_android.YoutubeDL.getInstance().init(getApplicationContext());
                return DownloadToolUpdate.update(getApplicationContext());
            },result->toast("下载工具已更新："+result))).setNeutralButton("查看项目",(d,w)->openUrl("https://github.com/JunkFood02/youtubedl-android")).setNegativeButton("关闭",null).show();
    }
    private void showAiAssistant() { reloadSongs();page="资料助手";render(); }
    private void showYoutubeLogin() {
        LinearLayout form=vertical();form.setPadding(dp(20),dp(14),dp(20),dp(14));
        form.addView(label(new YoutubeLogin(this).saved()?"已保存 YouTube 登录文件":"尚未导入 YouTube 登录文件",17,foreground));
        form.addView(text("需要先在电脑浏览器导出一个 YouTube 登录文件，再传到手机导入。cookies.txt 是文件，不是要在手机安装的插件。"));
        form.addView(button("在浏览器打开 YouTube",()->openInBrowser("https://www.youtube.com/")));
        form.addView(label("如何取得登录文件",18,foreground));
        form.addView(text("① 电脑 Chrome 安装 Get cookies.txt LOCALLY 扩展。\n② 电脑 Chrome 打开 youtube.com，并由你自己登录。\n③ 在 YouTube 页面点扩展图标，选择 Export／导出，保存为 cookies.txt（Netscape 格式）。只导出当前 YouTube 网站。\n④ 用 USB 文件传输把 cookies.txt 放到手机 Download 文件夹。\n⑤ 回到 AV7，点下方“选择登录文件”，在下载目录选中 cookies.txt，然后重新解析视频链接。"));
        form.addView(button("选择登录文件（cookies.txt）",()->pick(YOUTUBE_LOGIN,new String[]{"text/plain","application/octet-stream"})));
        form.addView(text("只在手机浏览器或 YouTube App 登录，不会自动产生这个文件，也不会把登录状态传给 AV7。AV7 加密保存 YouTube 记录；文件不需要发到聊天里。"));
        form.addView(button("查看官方登录文件说明",()->openUrl("https://github.com/yt-dlp/yt-dlp/wiki/FAQ#how-do-i-pass-cookies-to-yt-dlp")));
        form.addView(button("清除 AV7 中的 YouTube 登录",()->{try{new YoutubeLogin(this).clear();toast("AV7 中的 YouTube 登录已清除");}catch(Exception e){error("清除失败",e);}}));
        ScrollView scroll=new ScrollView(this);scroll.addView(form);
        dialog().setTitle("YouTube 登录与验证").setView(scroll).setPositiveButton("关闭",null).show();
    }
    private void renderAiAssistant() {
        heading("导入曲目表","粘贴带时间的曲目，在本地生成时间线");
        if(songs.isEmpty()){LinearLayout empty=card();empty.addView(text("先导入音乐，再添加曲目表。"));empty.addView(primary("去导入音乐",()->{page="导入";render();}));return;}
        JSONObject chosen=song(assistantSongId);if(chosen==null){chosen=songs.get(0);assistantSongId=chosen.optString("id");}final JSONObject item=chosen;
        LinearLayout target=card();section(target,"01","选择音乐","曲目表只应用到下方这首音乐或混音");
        target.addView(label(item.optString("title"),18,foreground));target.addView(label(item.optString("artist")+" · "+mixTime(item.optLong("durationMs")),13,secondary));
        target.addView(button("更换音乐",()->{String[] names=new String[songs.size()];for(int i=0;i<songs.size();i++)names[i]=songs.get(i).optString("title");dialog().setTitle("选择音乐").setItems(names,(d,index)->{assistantSongId=songs.get(index).optString("id");render();}).show();}));
        LinearLayout paste=card();section(paste,"02","粘贴曲目表","每行一个开始时间和歌名；61:00 表示 61 分钟");
        EditText input=input("00:00 Avicii - Levels\n06:45 Avicii - Shame On Me",assistantQuestion);input.setSingleLine(false);input.setMinLines(8);input.setGravity(Gravity.TOP);paste.addView(input);
        input.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){assistantQuestion=s.toString();}public void afterTextChanged(android.text.Editable text){}});
        paste.addView(button("从剪贴板粘贴",()->{android.content.ClipboardManager clipboard=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);android.content.ClipData clip=clipboard.getPrimaryClip();if(clip==null||clip.getItemCount()==0){toast("剪贴板没有文字");return;}CharSequence value=clip.getItemAt(0).getText();if(value==null){toast("请复制纯文字曲目表");return;}input.setText(value);}));
        paste.addView(primary("识别并预览曲目表",()->{try{showPastedReview(item,PastedTracklist.parse(input.getText().toString(),item.optLong("durationMs")));}catch(Exception e){error("曲目表未应用",e);}}));
        paste.addView(label("支持分:秒、时:分:秒，以及常见 Markdown 表格。解析不会联网，也不需要 API。",12,secondary));
        LinearLayout current=card();section(current,"03","现有时间线","应用新曲目表会替换此音乐的现有时间点");JSONArray tracks=item.optJSONArray("mixTracks");current.addView(label("现有曲目 "+(tracks==null?0:tracks.length())+" 个",13,accent));
        current.addView(button("查看并手动调整时间点",()->{selectedId=item.optString("id");page="编辑资料";render();}));
    }
    private void showPastedReview(JSONObject item,JSONObject parsed)throws Exception {
        LinearLayout form=vertical();form.setPadding(dp(20),dp(12),dp(20),dp(12));
        form.addView(label(item.optString("title"),18,foreground));JSONArray tracks=parsed.getJSONArray("tracks");form.addView(text("识别到 "+tracks.length()+" 个曲目。应用后替换这首音乐的时间线。"));
        JSONArray ignored=parsed.getJSONArray("ignoredLines");if(ignored.length()>0){form.addView(label("有 "+ignored.length()+" 行没有识别为曲目，请检查",14,accent));for(int i=0;i<Math.min(ignored.length(),5);i++){JSONObject line=ignored.getJSONObject(i);form.addView(text("第 "+line.optInt("line")+" 行："+line.optString("text")));}}
        for(int i=0;i<tracks.length();i++){JSONObject c=tracks.getJSONObject(i);form.addView(text(mixTime(c.getLong("startMs"))+" – "+mixTime(c.getLong("endMs"))+"\n"+c.optString("originalText")));}
        form.addView(label("时间按粘贴内容保存。应用后，可在编辑资料中逐个调整；音乐音轨、封面与背景保留。",12,secondary));
        ScrollView scroll=new ScrollView(this);scroll.addView(form);
        dialog().setTitle("曲目表预览").setView(scroll).setPositiveButton("应用到这首音乐",(d,w)->background("保存曲目表…",()->{JSONObject latest=store.find(item.getString("id"));if(latest==null)throw new java.io.IOException("音乐已不存在");JSONObject checked=PastedTracklist.parse(parsed.getString("originalText"),latest.optLong("durationMs"));store.patch(item.getString("id"),PastedTracklist.patch(checked));return true;},saved->{reloadSongs();selectedId=item.optString("id");page="编辑资料";assistantQuestion="";render();toast("已应用 "+tracks.length()+" 个曲目时间点");})).setNegativeButton("返回修改",null).show();
    }
    private void chooseAiConnection() {
        if(busy){toast("请等待当前操作完成后再切换 API");return;}
        try {AiConfiguration config=new AiConfiguration(this);JSONArray list=config.connections();String[] labels=new String[list.length()];for(int i=0;i<list.length();i++){JSONObject p=list.getJSONObject(i);labels[i]=p.optString("name")+" · "+p.optString("model")+(p.optBoolean("hasKey")?"\n密钥已保存":"\n尚未保存密钥");}
            dialog().setTitle("选择本次使用的 API").setItems(labels,(d,index)->{try{config.select(list.getJSONObject(index).getString("id"));render();toast("已切换 API");}catch(Exception e){error("切换失败",e);}}).setNegativeButton("管理配置",(d,w)->showAiConfiguration()).show();
        }catch(Exception e){error("读取配置失败",e);}
    }
    private void showAiConfiguration() {
        if(busy){toast("请等待当前操作完成后再修改 API");return;}
        AiConfiguration config=new AiConfiguration(this);String[] providers={"deepseek","kimi","custom"};String[] names={"DeepSeek","Kimi / Moonshot","自定义兼容 API"};
        final String[] chosen={config.selected()},kind={"custom"};
        LinearLayout form=vertical();form.setPadding(dp(20),dp(12),dp(20),dp(12));
        form.addView(label("多套 API 配置",20,foreground));form.addView(label("每套独立保存名称、模型、地址与密钥。同一家服务商也可以保存多套。",12,secondary));
        Button savedList=button("选择已保存配置",()->{});form.addView(savedList);
        EditText name=input("例如 API1、API2 或 Kimi资料整理",""),endpoint=input("HTTPS API 基础地址",""),model=input("模型名",""),key=input("粘贴 API 密钥","");
        Button add=button("新增一套配置",()->{});form.addView(add);
        form.addView(text("配置名称"));form.addView(name);
        Button provider=button("",()->{});form.addView(text("服务商"));form.addView(provider);
        form.addView(text("API 地址"));form.addView(endpoint);form.addView(text("模型名"));form.addView(model);form.addView(text("API 密钥"));
        TextView keySaved=label("",13,accent);form.addView(keySaved);form.addView(key);
        key.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);key.setSaveEnabled(false);key.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);key.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        TextView state=label("",12,secondary);form.addView(state);
        Runnable statusRefresh=()->{try{JSONObject p=config.profile(chosen[0]);boolean has=p.optBoolean("hasKey");keySaved.setText(has?"✓ 此配置的密钥已加密保存 · 不显示原文":"此配置尚未保存密钥");key.setHint(has?"留空保留已保存密钥；填入新密钥才替换":"粘贴此配置的 API 密钥");provider.setText(names[java.util.Arrays.asList(providers).indexOf(kind[0])]);state.setText(has?"再次保存或只改名称、模型，不会删除密钥。更换地址或服务商需重新填写密钥。":"此配置保留供后续功能使用；下载与曲目表不调用 API。");}catch(Exception e){state.setText("配置状态读取失败");}};
        Runnable load=()->{try{JSONObject p=config.profile(chosen[0]);kind[0]=p.optString("provider","custom");name.setText(p.optString("name"));endpoint.setText(p.optString("endpoint"));model.setText(p.optString("model"));key.setText("");savedList.setText(p.optString("name")+(chosen[0].equals(config.selected())?" · 当前使用":" · 已保存"));statusRefresh.run();}catch(Exception e){state.setText("配置读取失败");}};
        savedList.setOnClickListener(v->{try{JSONArray list=config.connections();String[] labels=new String[list.length()];for(int i=0;i<list.length();i++){JSONObject p=list.getJSONObject(i);labels[i]=p.optString("name")+" · "+p.optString("model");}dialog().setTitle("选择配置（先保存当前修改）").setItems(labels,(d,index)->{try{chosen[0]=list.getJSONObject(index).getString("id");load.run();}catch(Exception e){state.setText("配置读取失败");}}).show();}catch(Exception e){state.setText("配置读取失败");}});
        add.setOnClickListener(v->{try{chosen[0]="api-"+java.util.UUID.randomUUID();kind[0]="kimi";name.setText("API"+(config.connections().length()+1));endpoint.setText("https://api.moonshot.cn/v1");model.setText("kimi-k2.6");key.setText("");savedList.setText("新配置 · 尚未保存");statusRefresh.run();}catch(Exception e){state.setText("新增失败");}});
        provider.setOnClickListener(v->dialog().setTitle("服务商").setItems(names,(d,i)->{kind[0]=providers[i];provider.setText(names[i]);endpoint.setText(i==0?"https://api.deepseek.com":i==1?"https://api.moonshot.cn/v1":"");model.setText("");key.setText("");statusRefresh.run();}).show());
        form.addView(button("填写推荐模型",()->{if(kind[0].equals("kimi"))model.setText("kimi-k2.6");else if(kind[0].equals("deepseek"))model.setText("deepseek-flash");else toast("请填写服务商提供的工具调用模型名");}));
        form.addView(button("打开服务商官方平台",()->{if(kind[0].equals("kimi"))openUrl("https://platform.kimi.com/");else if(kind[0].equals("deepseek"))openUrl("https://platform.deepseek.com/");else toast("请从服务商官网创建密钥");}));
        form.addView(button("清除此配置的密钥",()->dialog().setTitle("清除密钥").setMessage("只清除当前这套配置的密钥，其他 API 配置保留。").setPositiveButton("清除",(d,w)->{config.clearKey(chosen[0]);key.setText("");statusRefresh.run();}).setNegativeButton("取消",null).show()));
        form.addView(label("曲目表在本地识别，不使用这些 API。保存不收费；主动连接测试会使用 API 额度。",12,secondary));
        Runnable save=()->{try{if(busy)throw new java.io.IOException("请等待当前操作完成再保存配置");config.saveConnection(chosen[0],name.getText().toString(),kind[0],endpoint.getText().toString(),model.getText().toString(),"chat",key.getText().toString());key.setText("");savedList.setText(name.getText()+" · 当前使用");statusRefresh.run();}catch(Exception e){throw new RuntimeException(e);}};
        form.addView(button("保存并测试连接",()->{try{save.run();background("测试 API 连接…",()->new AiResearch(this).test(),reply->dialog().setTitle("连接测试").setMessage(reply).setPositiveButton("确定",null).show());}catch(Exception e){state.setText(e.getCause()==null?e.getMessage():e.getCause().getMessage());}}));
        ScrollView scroll=new ScrollView(this);scroll.addView(form);load.run();
        AlertDialog modal=dialog().setTitle("API 配置").setView(scroll).setPositiveButton("保存并使用",null).setNegativeButton("取消",null).create();
        modal.setOnShowListener(d->modal.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{save.run();modal.dismiss();if(page.equals("资料助手")||page.equals("设置")||page.equals("导入"))render();toast("API 配置与密钥状态已保存");}catch(Exception e){state.setText(e.getCause()==null?e.getMessage():e.getCause().getMessage());}}));
        modal.setOnDismissListener(d->key.setText(""));modal.show();
    }
    private MetadataClient api() {
        String contact = preferences.getString("apiContact", "").trim();
        if (contact.isEmpty()) {
            dialog().setTitle("设置 API 联系标识").setMessage("请先在设置中填写自己的邮箱或公开联系网址，然后搜索在线资料。")
                    .setPositiveButton("打开设置", (d, w) -> { page = "设置"; render(); }).setNegativeButton("取消", null).show(); return null;
        }
        try { return new MetadataClient(this, contact); }
        catch (Exception e) { error("API 联系标识无效", e); return null; }
    }
    private String recordingArtist(JSONObject recording) {
        JSONArray credit = recording.optJSONArray("artist-credit"); StringBuilder result = new StringBuilder();
        if (credit != null) for (int i = 0; i < credit.length(); i++) {
            JSONObject entry = credit.optJSONObject(i); if (entry == null) continue;
            JSONObject artist = entry.optJSONObject("artist"); result.append(entry.optString("name", artist == null ? "" : artist.optString("name"))).append(entry.optString("joinphrase"));
        }
        return result.toString();
    }
    private void searchRecording(JSONObject song) {
        if (song == null) return; MetadataClient client = api(); if (client == null) return;
        String id = song.optString("id");
        background("搜索歌曲…", () -> client.searchRecordings(song.optString("title"), song.optString("artist")), candidates -> {
            if (candidates == null || candidates.length() == 0) { toast("未找到候选歌曲，可继续保留手动资料"); return; }
            String[] labels = new String[candidates.length()];
            for (int i = 0; i < labels.length; i++) { JSONObject candidate = candidates.optJSONObject(i);
                labels[i] = candidate.optString("title") + " — " + recordingArtist(candidate) + (candidate.optString("disambiguation").isEmpty() ? "" : "\n" + candidate.optString("disambiguation")); }
            dialog().setTitle("选择候选歌曲").setItems(labels, (d, which) -> {
                JSONObject candidate = candidates.optJSONObject(which);
                dialog().setTitle("确认歌曲资料").setMessage(labels[which] + "\n\n请核对 Demo、现场版和 Remix 等版本。确认后更新歌名与艺术家，保留现有专辑、封面、背景和歌词。")
                        .setPositiveButton("确认使用", (dialog, w) -> {
                            try {
                                JSONObject changes = new JSONObject().put("title", candidate.optString("title")).put("recordingMbid", candidate.optString("id"));
                                String artistName = recordingArtist(candidate); if (!artistName.isEmpty()) changes.put("artist", artistName);
                                JSONArray credits = candidate.optJSONArray("artist-credit");
                                if (credits != null && credits.length() > 0) {
                                    JSONObject credit = credits.optJSONObject(0), artist = credit == null ? null : credit.optJSONObject("artist");
                                    if (artist != null) changes.put("artistMbid", artist.optString("id")).put("artistData", new JSONObject());
                                }
                                store.patch(id, changes); refreshMetadata(id); render(); toast("歌曲资料已更新");
                            } catch (Exception e) { error("资料保存失败", e); }
                        }).setNegativeButton("取消", null).show();
            }).setNegativeButton("取消", null).show();
        });
    }
    private void searchArtist(JSONObject song) {
        if (song == null) return; MetadataClient client = api(); if (client == null) return; String id = song.optString("id");
        background("搜索艺术家…", () -> client.searchArtists(song.optString("artist")), candidates -> {
            if (candidates == null || candidates.length() == 0) { toast("未找到候选艺术家"); return; }
            String[] labels = new String[candidates.length()];
            for (int i = 0; i < labels.length; i++) { JSONObject artist = candidates.optJSONObject(i);
                labels[i] = artist.optString("name") + " · " + artist.optString("type", "") + " " + artist.optString("country", "") +
                        (artist.optString("disambiguation").isEmpty() ? "" : "\n" + artist.optString("disambiguation")); }
            dialog().setTitle("选择候选艺术家").setItems(labels, (d, which) -> {
                JSONObject artist = candidates.optJSONObject(which);
                dialog().setTitle("确认艺术家").setMessage(labels[which] + "\n\n确认后更新艺术家名称并获取资料与奖项。")
                        .setPositiveButton("确认使用", (dialog, w) -> {
                            try { store.patch(id, new JSONObject().put("artist", artist.optString("name")).put("artistMbid", artist.optString("id")).put("artistData", new JSONObject()));
                                refreshMetadata(id); fetchArtist(song(id), client); }
                            catch (Exception e) { error("资料保存失败", e); }
                        }).setNegativeButton("取消", null).show();
            }).setNegativeButton("取消", null).show();
        });
    }
    private void artistInfo(JSONObject song) {
        if (song == null) return; JSONObject cached = song.optJSONObject("artistData");
        if (cached != null && cached.length() > 0) { displayArtist(cached, song); return; }
        if (song.optString("artistMbid").isEmpty()) { searchArtist(song); return; }
        MetadataClient client = api(); if (client != null) fetchArtist(song, client);
    }
    private void fetchArtist(JSONObject song, MetadataClient client) {
        String id = song.optString("id"), mbid = song.optString("artistMbid");
        background("获取艺术家资料…", () -> {
            JSONObject details = client.artistDetails(mbid); String wikidata = ""; JSONArray relations = details.optJSONArray("relations");
            if (relations != null) for (int i = 0; i < relations.length(); i++) {
                JSONObject relation = relations.optJSONObject(i); if (relation == null || !relation.optString("type").equals("wikidata")) continue;
                JSONObject url = relation.optJSONObject("url"); String resource = url == null ? "" : url.optString("resource");
                String code = resource.substring(resource.lastIndexOf('/') + 1); if (code.matches("Q[1-9][0-9]*")) wikidata = code;
            }
            JSONObject cache = new JSONObject().put("details", details).put("wikidataId", wikidata).put("cachedAt", System.currentTimeMillis());
            if (!wikidata.isEmpty()) {
                try { cache.put("awards", client.awards(wikidata)); }
                catch (Exception e) { cache.put("awards", new JSONArray()).put("awardsError", e.getMessage() == null ? "奖项服务暂不可用" : e.getMessage()); }
            } else cache.put("awards", new JSONArray());
            store.patch(id, new JSONObject().put("artistData", cache)); return cache;
        }, cache -> { reloadSongs(); displayArtist(cache, song(id)); });
    }
    private void displayArtist(JSONObject data, JSONObject song) {
        if (song == null) return;
        JSONObject details = data.optJSONObject("details"); if (details == null) details = data;
        ScrollView scroll = new ScrollView(this); LinearLayout content = vertical(); content.setPadding(dp(22), dp(12), dp(22), dp(12)); scroll.addView(content);
        content.addView(label(details.optString("name", song.optString("artist")), 22, foreground));
        content.addView(text("类型：" + details.optString("type", "未提供") + "\n地区：" + details.optString("country", "未提供")));
        JSONObject life = details.optJSONObject("life-span"); if (life != null && !life.optString("begin").isEmpty()) content.addView(text("起始日期：" + life.optString("begin")));
        if (!details.optString("disambiguation").isEmpty()) content.addView(text(details.optString("disambiguation")));
        content.addView(button("MusicBrainz 来源", () -> openUrl("https://musicbrainz.org/artist/" + song.optString("artistMbid"))));
        gap(content, 10); content.addView(label("奖项记录", 18, foreground));
        content.addView(label("公开数据库可能缺项。记录表示数据库中的获奖陈述，来源数量仅表示其附带引用，不能代替核实。", 12, secondary));
        JSONArray awards = data.optJSONArray("awards");
        if (awards == null || awards.length() == 0) content.addView(text(data.optString("awardsError", "未查询到奖项记录，不表示从未获奖。")));
        else for (int i = 0; i < awards.length(); i++) {
            JSONObject award = awards.optJSONObject(i); if (award == null) continue;
            String year = award.optString("year"), title = award.optString("award");
            content.addView(text(title + (year.isEmpty() ? "" : " · " + year)));
            content.addView(label("引用数量：" + award.optInt("referenceCount") + " · 陈述级别：" + award.optString("rank", "normal"), 12, secondary));
            if (!award.optString("source").isEmpty()) content.addView(button("查看 Wikidata 记录", () -> openUrl(award.optString("source"))));
            JSONArray references = award.optJSONArray("referenceUrls");
            if (references != null) for (int j = 0; j < Math.min(3, references.length()); j++) {
                String url = references.optString(j); content.addView(button("查看引用 " + (j + 1), () -> openUrl(url)));
            }
        }
        String wikidata = data.optString("wikidataId"); if (!wikidata.isEmpty()) content.addView(button("Wikidata 来源", () -> openUrl("https://www.wikidata.org/wiki/" + wikidata)));
        AlertDialog dialog = dialog().setTitle("艺术家资料").setView(scroll).setPositiveButton("关闭", null)
                .setNeutralButton("刷新资料", (d, w) -> { MetadataClient client = api(); if (client != null) fetchArtist(song, client.forceRefresh()); }).create(); dialog.show();
    }
    private void openUrl(String url) {
        try { Uri uri = Uri.parse(url); if (!("https".equals(uri.getScheme()) || "http".equals(uri.getScheme()))) throw new IllegalArgumentException("无效网址");
            startActivity(new Intent(Intent.ACTION_VIEW, uri)); }
        catch (Exception e) { error("无法打开来源链接", e); }
    }
    private void openInBrowser(String url) {
        try{
            List<android.content.pm.ResolveInfo> browsers=BrowserOpening.browsers(this);
            if(browsers.isEmpty())throw new java.io.IOException("未找到可用的网页浏览器，请先安装或启用浏览器");
            if(browsers.size()==1){startActivity(BrowserOpening.intent(url,browsers.get(0).activityInfo.packageName));return;}
            String[] names=new String[browsers.size()];for(int i=0;i<names.length;i++)names[i]=browsers.get(i).loadLabel(getPackageManager()).toString();
            dialog().setTitle("选择网页浏览器").setItems(names,(d,which)->{try{startActivity(BrowserOpening.intent(url,browsers.get(which).activityInfo.packageName));}catch(Exception e){error("无法打开浏览器",e);}}).setNegativeButton("取消",null).show();
        }catch(Exception e){error("无法打开浏览器",e);}
    }

    private void pick(int request, String[] types) {
        if (busy) { toast("请等待当前操作完成"); return; }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(types.length == 1 ? types[0] : "*/*");
        if (types.length > 1) intent.putExtra(Intent.EXTRA_MIME_TYPES, types);
        try { startActivityForResult(intent, request); } catch (Exception e) { error("无法打开文件选择器", e); }
    }
    private void createBackup() {
        if(busy){toast("请等待当前操作完成");return;}
        dialog().setTitle("个人音乐备份").setMessage("ZIP 备份包含实际音频，仅供本人备份、恢复或迁移。未经授权，请勿把备份或解压后的歌曲分享给他人。")
            .setPositiveButton("继续导出",(d,w)->createBackupFile()).setNegativeButton("取消",null).show();
    }
    private void createBackupFile() {
        if (busy) { toast("请等待当前操作完成"); return; }
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip")
                .putExtra(Intent.EXTRA_TITLE, "AV7-" + new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(new java.util.Date()) + ".zip");
        try { startActivityForResult(intent, EXPORT_BACKUP); } catch (Exception e) { error("无法创建备份文件", e); }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data); if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData(); String id = imageSongId;
        switch (request) {
            case YOUTUBE_LOGIN:
                background("保存 YouTube 登录…",()->{new YoutubeLogin(this).importFile(uri);return true;},done->{toast("YouTube 登录文件已加密保存，请重试链接导入");render();});break;
            case IMPORT_MEDIA:
                importMedia(uri); break;
            case COVER: case SONG_BACKGROUND: case GLOBAL_BACKGROUND:
                background("保存图片…", () -> {
                    String name = importer.importImage(uri);
                    if (request == GLOBAL_BACKGROUND) preferences.edit().putString("globalBackground", name).commit();
                    else store.patch(id, new JSONObject().put(request == COVER ? "cover" : "background", name));
                    return name;
                }, name -> { refreshMetadata(id); render(); toast("图片已更新"); }); break;
            case LYRICS:
                background("读取歌词…", () -> {
                    try (InputStream input = getContentResolver().openInputStream(uri)) {
                        if (input == null) throw new java.io.IOException("无法读取歌词文件");
                        return LyricText.decode(Streams.read(input, LyricText.MAX_BYTES));
                    }
                }, value -> editLyrics(id, value)); break;
            case EXPORT_BACKUP:
                background("导出备份…", () -> { BackupManager.exportZip(this, uri); return true; }, done -> toast("备份已导出")); break;
            case RESTORE_BACKUP:
                background("恢复备份…", () -> BackupManager.restoreZip(this, uri), added -> {
                    page = "音乐库"; reloadSongs(); render(); toast("已恢复 " + added + " 首歌曲");
                }); break;
        }
    }
    private void importMedia(Uri uri) {
        background("导入媒体…", () -> importer.importMedia(uri), item -> { reloadSongs(); selectedId = item.optString("id"); page = "编辑资料"; render(); toast("导入完成"); });
    }
    private <T> void background(String message, Task<T> task, Consumer<T> done) {
        if (busy) { toast("请等待当前操作完成"); return; }
        busy = true; taskState(message);
        worker.execute(() -> {
            try {
                T result = task.run(); main.post(() -> {
                    busy = false; if (isFinishing() || isDestroyed()) return;
                    taskState("本地音乐播放器"); done.accept(result);
                });
            } catch (Exception e) { main.post(() -> { busy = false; if (!isFinishing() && !isDestroyed()) {
                taskState("本地音乐播放器"); error("操作失败", e);
            } }); }
        });
    }
    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }
    private AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(this, dark ? android.R.style.Theme_Material_Dialog_Alert : android.R.style.Theme_Material_Light_Dialog_Alert);
    }
    private void error(String title, Exception e) {
        if (isFinishing() || isDestroyed()) return;
        String message = e.getMessage();
        if(message!=null&&message.contains("网站要求登录或验证")&&message.contains("YouTube")){
            dialog().setTitle("YouTube 要求登录验证").setMessage("当前连接被 YouTube 要求登录或验证。可先在默认浏览器完成登录，再导入 YouTube cookies.txt。浏览器登录状态不会自动传给下载工具。")
                .setPositiveButton("登录与验证",(d,w)->showYoutubeLogin()).setNegativeButton("关闭",null).show();return;
        }
        dialog().setTitle(title).setMessage(message == null ? "请重试" : message).setPositiveButton("确定", null).show();
    }
}
