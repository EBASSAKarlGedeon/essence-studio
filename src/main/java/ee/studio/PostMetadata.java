package ee.studio;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves a TikTok post's identity and, for photo posts, its public music URL.
 * The page is only read from normalized, allowlisted TikTok post paths.
 */
final class PostMetadata {
    private static final Pattern SCRIPT=Pattern.compile(
        "<script\\b[^>]{0,512}\\bid=[\"'](?:__UNIVERSAL_DATA_FOR_REHYDRATION__|api-data)[\"'][^>]{0,512}>");
    private static HttpURLConnection request(String url,String method) throws IOException {
        if(!url.equals(SoundLink.clean(url)) || url.isEmpty())throw new IOException("Invalid post");
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setRequestMethod(method);
        c.setConnectTimeout(4500);
        c.setReadTimeout(5500);
        c.setUseCaches(false);
        c.setRequestProperty("Accept","text/html");
        c.setRequestProperty("User-Agent","Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36");
        return c;
    }

    static String resolve(String link) throws IOException {
        String url=SoundLink.clean(link);
        for(int i=0;i<3 && SoundLink.shortUrl(url);i++){
            HttpURLConnection c=request(url,"HEAD");
            try{
                int status=c.getResponseCode();
                if(status<300 || status>=400)throw new IOException("No redirect");
                url=SoundLink.clean(c.getHeaderField("Location"));
            } finally {c.disconnect();}
        }
        if(url.isEmpty() || SoundLink.shortUrl(url))throw new IOException("Unresolved post");
        return url;
    }

    static final class Identity {
        final String vid;
        final String playUrl;
        final String soundLabel;
        final int seconds;
        final int audioSeconds;
        final boolean photo;
        Identity(String vid,int seconds){this(vid,seconds,"",0,false,null);}
        Identity(String vid,int seconds,String playUrl,int audioSeconds,boolean photo,JSONObject music){
            soundLabel=music==null?"Son TikTok":formatSound(
                music.isNull("title")?"":music.optString("title",""),
                music.isNull("authorName")?"":music.optString("authorName",""),
                music.optBoolean("original",false));
            this.vid=vid;this.seconds=seconds;this.playUrl=playUrl;
            this.audioSeconds=audioSeconds;this.photo=photo;
        }
    }

    private static String formatSound(String title,String artist,boolean original){
        title=title.trim().replaceAll("\\s+"," ");
        artist=artist.trim().replaceAll("\\s+"," ");
        String generic="(?iu)^(?:original sound|son original)(?: *[-–—:] *|$)";
        if(original || title.matches(generic+".*")){
            if(artist.isEmpty() && title.matches(generic+".*"))artist=title.replaceFirst(generic,"").trim();
            return artist.isEmpty()?(title.isEmpty()?"Son TikTok":title):"Son original — "+artist;
        }
        if(title.isEmpty())title="Son TikTok";
        return artist.isEmpty() || title.equalsIgnoreCase(artist)?title:title+" — "+artist;
    }

    static Identity identity(String canonical) throws IOException {
        String normalized=SoundLink.clean(canonical);
        if(normalized.isEmpty() || SoundLink.shortUrl(normalized) ||
           (!normalized.contains("/video/") && !normalized.contains("/photo/")))
            throw new IOException("Expected post");
        HttpURLConnection c=request(normalized,"GET");
        try{
            if(c.getResponseCode()!=200 || c.getContentType()==null ||
               !c.getContentType().toLowerCase(Locale.ROOT).split(";")[0].trim().equals("text/html"))
                throw new IOException("Post metadata unavailable");
            try(InputStream in=c.getInputStream();ByteArrayOutputStream html=new ByteArrayOutputStream()){
                byte[] b=new byte[8192];
                for(int n;(n=in.read(b))!=-1;){
                    if(Thread.interrupted() || html.size()+n>1800000)throw new IOException("Post limit");
                    html.write(b,0,n);
                }
                return parse(html.toString(StandardCharsets.UTF_8.name()),SoundLink.id(normalized));
            }
        }finally{c.disconnect();}
    }

    static Identity parse(String html,String id) throws IOException {
        Matcher tag=SCRIPT.matcher(html);
        while(tag.find()){
            int end=html.indexOf("</script>",tag.end());
            if(end<=tag.end())continue;
            try{
                JSONObject item=findItem(new JSONObject(html.substring(tag.end(),end)),id,0);
                if(item!=null)return identity(item,id);
            }catch(JSONException ignored){/* Try the next embedded JSON object. */}
        }
        throw new IOException("Post identity missing or inconsistent");
    }

    private static JSONObject findItem(Object node,String id,int depth){
        if(node==null || depth>12)return null;
        if(node instanceof JSONObject){
            JSONObject object=(JSONObject)node;
            JSONObject item=object.optJSONObject("itemStruct");
            if(item!=null && id.equals(item.optString("id","")))return item;
            Iterator<String> keys=object.keys();
            while(keys.hasNext()){
                JSONObject found=findItem(object.opt(keys.next()),id,depth+1);
                if(found!=null)return found;
            }
        }else if(node instanceof JSONArray){
            JSONArray array=(JSONArray)node;
            for(int i=0;i<array.length();i++){
                JSONObject found=findItem(array.opt(i),id,depth+1);
                if(found!=null)return found;
            }
        }
        return null;
    }

    private static Identity identity(JSONObject item,String id)throws IOException{
        if(!id.equals(item.optString("id","")))throw new IOException("Post id mismatch");
        JSONObject video=item.optJSONObject("video");
        JSONObject music=item.optJSONObject("music");
        String playUrl=mediaUrl(music==null?"":music.optString("playUrl",""));
        int audioSeconds=Math.max(0,music==null?0:music.optInt("duration",0));
        boolean isPhoto=item.optJSONObject("imagePost")!=null ||
            (video!=null && video.optString("videoID","").isEmpty() && video.optInt("duration",0)==0);
        if(isPhoto){
            if(playUrl.isEmpty())throw new IOException("Photo music missing");
            return new Identity("",audioSeconds,playUrl,audioSeconds,true,music);
        }
        if(video==null)throw new IOException("Missing video identity");
        String vid=video.optString("videoID","");
        if(!vid.isEmpty() && !vid.matches("v[0-9A-Za-z]{31}"))throw new IOException("Missing video identity");
        // Current pages omit videoID on video posts; the sound URL still identifies the post.
        if(vid.isEmpty() && playUrl.isEmpty())throw new IOException("Missing video identity");
        return new Identity(vid,Math.max(0,video.optInt("duration",0)),playUrl,audioSeconds,false,music);
    }

    private static String mediaUrl(String raw)throws IOException{
        if(raw==null || raw.isEmpty() || raw.length()>4096)return "";
        try{
            URI uri=URI.create(raw);
            String host=uri.getHost()==null?"":uri.getHost().toLowerCase(Locale.ROOT);
            if(!"https".equalsIgnoreCase(uri.getScheme()) || uri.getRawUserInfo()!=null ||
               uri.getPort()!=-1 || !allowedMediaHost(host) ||
               uri.getRawPath()==null || !uri.getRawPath().startsWith("/"))return "";
            return raw;
        }catch(IllegalArgumentException ex){return "";}
    }

    private static boolean allowedMediaHost(String host){
        return host.equals("tiktok.com") || host.endsWith(".tiktok.com") ||
            host.equals("tiktokcdn.com") || host.endsWith(".tiktokcdn.com") ||
            host.equals("tiktokcdn-us.com") || host.endsWith(".tiktokcdn-us.com") ||
            host.equals("tiktokv.com") || host.endsWith(".tiktokv.com") ||
            host.equals("ttwstatic.com") || host.endsWith(".ttwstatic.com");
    }
}
