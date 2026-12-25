package app.echo.local;

import org.json.*;

final class TracklistChecks {
    static final String SAMPLE="""
00:00  Avicii & Nicky Romero - I Could Be The One (Nicktim) + DubVision Remix + Disclosure - White Noise (Intro Mashup)
06:45  Avicii - Shame On Me
11:12  Avicii - Long Road To Hell
15:22  Sub Focus - Turn Back Time
19:05  Avicii - You Make Me
23:10  Avicii ft.Mike Posner - Stay With You
26:40  All You Need Is Love vs The Tracks Of My Tears (Acapella Mashup)
30:08  Lenny Kravitz - Superlove vs Calvin Harris - Sweet Nothing (Alesso Mashup)
34:30  Syn Cole - April
37:15  Steve Angello & Sebastian Ingrosso - Reload
40:40  Jacob Plant - Fire
43:55  Andy Moor & Ashley Wallbridge - Crush
47:20  Avicii - Dear Boy
51:10  Hope There's Someone (Avicii Remix)
55:00  Avicii - Hey Brother (Brass & Club Version)
61:00  Avicii - Levels
68:20  Avicii - Wake Me Up
76:10  Avicii - Lay Me Down
82:30  Avicii - Silhouettes
87:00  Outro
""";
    static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    static void run()throws Exception {
        JSONObject parsed=PastedTracklist.parse(SAMPLE,5468787);JSONArray tracks=parsed.getJSONArray("tracks");
        check(tracks.length()==20&&parsed.getJSONArray("ignoredLines").length()==0,"Sample lost tracks");
        check(tracks.getJSONObject(15).getLong("startMs")==3660000,"61 minutes parsed as hour or seconds");
        check(tracks.getJSONObject(19).getLong("endMs")==5468787,"Last track does not end at audio duration");
        check(tracks.getJSONObject(1).getString("artist").equals("Avicii")&&tracks.getJSONObject(1).getString("title").equals("Shame On Me"),"Artist and title parsing");
        check(tracks.getJSONObject(6).getString("title").startsWith("All You Need Is Love")&&tracks.getJSONObject(6).getString("artist").isEmpty(),"Invented artist for title-only entry");
        check(PastedTracklist.parse("01:01:00 Levels\n[02:00] Alpha",4000000).getJSONArray("tracks").getJSONObject(0).getLong("startMs")==120000,"Hour notation or sorting failed");
        check(PastedTracklist.parse("| 时间 | 歌名 |\n| --- | --- |\n| 00:00 | Avicii - Levels |\n| 06:45 | Shame On Me |",1000000).getJSONArray("tracks").length()==2,"Markdown table failed");
        check(PastedTracklist.parse("01. [00:00] Avicii - Levels\n02. 06：45 Shame On Me",1000000).getJSONArray("tracks").length()==2,"Numbered/fullwidth table failed");
        check(PastedTracklist.patch(parsed).optBoolean("mixTracksEdited")&&PastedTracklist.patch(parsed).getJSONArray("timelineCandidates").length()==0,"Manual timeline replacement wrong");
        reject("00:00 Alpha\n00:00 Beta",1000000);reject("06:99 Invalid",1000000);reject("100:00 Beyond duration",1000000);reject("01:61:00 Invalid hour",10000000);reject("text only",1000000);
        check(TimelineReview.metadata(new JSONObject().put("album",JSONObject.NULL),"album","未填写").equals("未填写"),"Null metadata display wrong");
    }
    private static void reject(String text,long duration)throws Exception {try{PastedTracklist.parse(text,duration);throw new AssertionError("Invalid table accepted: "+text);}catch(java.io.IOException expected){}}
}
