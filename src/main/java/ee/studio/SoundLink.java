package ee.studio;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only post paths and short links. Discard the sender's query parameters and fragments. */
final class SoundLink {
    private static final Pattern URL=Pattern.compile("(?i)https://[a-z0-9.-]+/[^\\s<>\"\\p{Z}]+");
    private static final Pattern VIDEO=Pattern.compile("/(?:@[A-Za-z0-9_.]{1,64}/)?video/([0-9]{1,22})");
    private static final Pattern PHOTO=Pattern.compile("/(?:@[A-Za-z0-9_.]{1,64}/)?photo/([0-9]{1,22})");
    private static final Pattern SOUND=Pattern.compile("/(?:music|sound)/(?:[^/]*-)?([0-9]{1,22})");
    private static final Pattern SHORT=Pattern.compile("/([a-zA-Z0-9_-]{2,64})");

    static String clean(String input) {
        if(input==null || input.length()>4096)return "";
        try {
            URI uri=URI.create(input);
            if(!"https".equalsIgnoreCase(uri.getScheme()) || uri.getRawUserInfo()!=null ||
               uri.getPort()!=-1 || uri.getHost()==null)return "";
            String host=uri.getHost().toLowerCase(Locale.ROOT);
            String path=uri.getRawPath().replaceAll("/+$","");
            if(path.contains("..") || path.contains("//"))return "";
            if(host.equals("vt.tiktok.com") || host.equals("vm.tiktok.com")) {
                if(!SHORT.matcher(path).matches())return "";
                return "https://"+host+path+"/";
            }
            if(!host.equals("tiktok.com") && !host.equals("www.tiktok.com") && !host.equals("m.tiktok.com"))return "";
            if(path.startsWith("/t/") && SHORT.matcher(path.substring(2)).matches())
                return "https://www.tiktok.com"+path+"/";
            if(!VIDEO.matcher(path).matches() && !PHOTO.matcher(path).matches() && !SOUND.matcher(path).matches())return "";
            return "https://www.tiktok.com"+path;
        } catch(IllegalArgumentException e){return "";}
    }

    static String parse(String text) {
        if(text==null)return "";
        Matcher m=URL.matcher(text.substring(0,Math.min(text.length(),16384)));
        while(m.find()) {
            String url=clean(m.group().replaceAll("[.,!?)\\]}]+$",""));
            if(!url.isEmpty())return url;
        }
        return "";
    }

    static boolean shortUrl(String cleanUrl) {return !cleanUrl.isEmpty() && cleanUrl.endsWith("/");}

    static boolean isPhoto(String url) {
        String normalized=clean(url);
        if(normalized.isEmpty() || shortUrl(normalized))return false;
        return PHOTO.matcher(URI.create(normalized).getRawPath()).matches();
    }

    static String id(String url) {
        String normalized=clean(url);
        if(normalized.isEmpty())return "";
        String path=URI.create(normalized).getRawPath();
        if(shortUrl(normalized))return path.substring(path.lastIndexOf('/',path.length()-2)+1,path.length()-1);
        Matcher m=VIDEO.matcher(path);
        if(m.matches())return m.group(1);
        m=PHOTO.matcher(path);
        if(m.matches())return m.group(1);
        m=SOUND.matcher(path);
        return m.matches()?m.group(1):"";
    }

    static boolean videoFile(String name) {
        return name!=null && name.toLowerCase(Locale.ROOT).matches(".*\\.(mp4|m4v|mov)");
    }
    static boolean matches(String id,String name) {
        return id!=null && !id.isEmpty() && name!=null && name.startsWith(id+".")
            && name.substring(id.length()+1).matches("(?i)mp4|m4v|mov|m4a");
    }
}

