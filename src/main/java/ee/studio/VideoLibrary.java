package ee.studio;

import android.Manifest;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.util.Log;
import androidx.core.content.IntentCompat;

import java.io.FileInputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

final class VideoLibrary {
    private static final String TAG="Studio";
    private final Context context;
    private final ContentResolver resolver;
    private final SharedPreferences prefs;
    private final Map<Uri,String> files=new LinkedHashMap<>();
    private boolean folderError;

    VideoLibrary(Context app,SharedPreferences preferences){
        context=app;
        resolver=app.getContentResolver();
        prefs=preferences;
    }
    static String[] permissions(){
        if(Build.VERSION.SDK_INT>=34)return new String[]{Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED};
        if(Build.VERSION.SDK_INT>=33)return new String[]{Manifest.permission.READ_MEDIA_VIDEO};
        return new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
    }
    static boolean galleryAllowed(Context c){
        for(String p:permissions())if(c.checkSelfPermission(p)==android.content.pm.PackageManager.PERMISSION_GRANTED)return true;
        return false;
    }
    static String sharedText(Intent intent){
        CharSequence text=intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        String url=SoundLink.parse(text==null?null:text.toString());
        if(!url.isEmpty())return url;
        ClipData clip=intent.getClipData();
        if(clip!=null)for(int i=0;i<Math.min(clip.getItemCount(),8);i++){
            ClipData.Item item=clip.getItemAt(i);
            CharSequence label=item.getText();
            url=SoundLink.parse(label==null?null:label.toString());
            if(url.isEmpty() && item.getUri()!=null)url=SoundLink.clean(item.getUri().toString());
            if(!url.isEmpty())return url;
        }
        return SoundLink.clean(intent.getDataString());
    }
    private boolean video(Uri uri){
        if(uri==null || !"content".equals(uri.getScheme()))return false;
        try{
            String type=resolver.getType(uri);
            return type!=null && type.startsWith("video/");
        }catch(RuntimeException ex){return false;}
    }
    private Uri sharedVideo(Intent intent){
        if(!Intent.ACTION_SEND.equals(intent.getAction()))return null;
        Uri stream=IntentCompat.getParcelableExtra(intent,Intent.EXTRA_STREAM,Uri.class);
        if(video(stream))return stream;
        ClipData clip=intent.getClipData();
        if(clip!=null)for(int i=0;i<Math.min(8,clip.getItemCount());i++){
            Uri candidate=clip.getItemAt(i).getUri();
            if(video(candidate))return candidate;
        }
        return video(intent.getData())?intent.getData():null;
    }

    static final class Match {
        final Uri uri;
        final String kind;
        final int postSeconds;
        Match(Uri uri,String kind,int seconds){this.uri=uri;this.kind=kind;postSeconds=seconds;}
    }
    static final class Unavailable extends Exception {
        Unavailable(String message){super(message);}
    }

    Match find(Intent intent,String link)throws Unavailable{
        Uri attached=sharedVideo(intent);
        if(attached!=null){
            if((intent.getFlags()&Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)!=0)try{
                resolver.takePersistableUriPermission(attached,Intent.FLAG_GRANT_READ_URI_PERMISSION);
            }catch(SecurityException ignored){/* Still usable for this share. */}
            return new Match(attached,"attachment",0);
        }
        if(link.isEmpty())throw new Unavailable("Partagez une vidéo ou son lien TikTok");
        addFolder();
        for(UriPermission p:resolver.getPersistedUriPermissions()){
            Uri u=p.getUri();
            if(p.isReadPermission() && !DocumentsContract.isTreeUri(u) && video(u))files.put(u,"");
        }
        if(galleryAllowed(context))addGallery();
        String key=SoundLink.id(link);
        Match exact=named(key);
        if(exact!=null)return exact;
        if(files.isEmpty()){
            if(folderError)throw new Unavailable("Dossier inaccessible · vérifiez l’accès");
            throw new Unavailable("Vidéo absente · accès à la Galerie requis si elle est déjà enregistrée");
        }
        try{
            String canonical=SoundLink.shortUrl(link)?prefs.getString("post:"+link,""):link;
            if(canonical.isEmpty())canonical=PostMetadata.resolve(link);
            String postId=SoundLink.id(canonical);
            if(!postId.equals(key)){
                exact=named(postId);
                if(exact!=null)return exact;
            }
            if(!canonical.contains("/video/"))throw new Unavailable("Partagez le lien de la vidéo TikTok");
            String saved=prefs.getString("identity:"+postId,"");
            PostMetadata.Identity identity=saved.isEmpty()?PostMetadata.identity(canonical):
                new PostMetadata.Identity(saved,prefs.getInt("seconds:"+postId,0));
            Log.i(TAG,"Video post "+postId+" identity obtained, cached="+!saved.isEmpty());
            for(Map.Entry<Uri,String> row:files.entrySet()){
                if(Thread.currentThread().isInterrupted())throw new IOException("Cancelled");
                if(!row.getValue().isEmpty() && !SoundLink.videoFile(row.getValue()))continue;
                if(identity.vid.isEmpty() || !identity.vid.equals(tag(row.getKey())))continue;
                SharedPreferences.Editor editor=prefs.edit()
                    .putString("identity:"+postId,identity.vid).putInt("seconds:"+postId,identity.seconds);
                if(SoundLink.shortUrl(link))editor.putString("post:"+link,canonical);
                editor.apply();
                return new Match(row.getKey(),"metadata",identity.seconds);
            }
        }catch(IOException ex){
            Log.i(TAG,"Post metadata unavailable: "+ex.getClass().getSimpleName());
            throw new Unavailable("Lien non vérifié · réessayez ou partagez la vidéo depuis Galerie");
        }
        throw new Unavailable("Vidéo introuvable dans les vidéos autorisées");
    }

    private Match named(String key){
        for(boolean wantVideo:new boolean[]{true,false})for(Map.Entry<Uri,String> row:files.entrySet()){
            String name=row.getValue();
            if(SoundLink.matches(key,name) && wantVideo==SoundLink.videoFile(name))
                return new Match(row.getKey(),wantVideo?"named-video":"named-audio",0);
        }
        return null;
    }

    private void addFolder(){
        if(!prefs.contains("library"))return;
        try{
            Uri root=Uri.parse(prefs.getString("library",""));
            Uri list=DocumentsContract.buildChildDocumentsUriUsingTree(root,DocumentsContract.getTreeDocumentId(root));
            try(Cursor c=resolver.query(list,new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    OpenableColumns.DISPLAY_NAME},null,null,null)){
                if(c==null){folderError=true;return;}
                while(c.moveToNext()){
                    String name=c.getString(1);
                    if(name!=null && (SoundLink.videoFile(name) || name.matches("(?i).*\\.m4a")))
                        files.put(DocumentsContract.buildDocumentUriUsingTree(root,c.getString(0)),name);
                }
            }
        }catch(RuntimeException ex){folderError=true;}
    }

    private void addGallery(){
        Uri collection=MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
        String[] columns={MediaStore.MediaColumns._ID,OpenableColumns.DISPLAY_NAME,MediaStore.MediaColumns.OWNER_PACKAGE_NAME};
        try(Cursor c=resolver.query(collection,columns,null,null,MediaStore.MediaColumns.DATE_ADDED+" DESC")){
            if(c==null)return;
            while(c.moveToNext()){
                String name=c.getString(1),owner=c.getString(2);
                // Avoid opening personal camera videos. Limit work to TikTok saves or ID filenames.
                if(!SoundLink.videoFile(name))continue;
                if(!"com.zhiliaoapp.musically".equals(owner) && !"com.ss.android.ugc.trill".equals(owner)
                    && !name.matches("(?i)([0-9a-f]{32}|[0-9]{15,22}|TikTok[ _.-].*)\\.(mp4|mov|m4v)"))continue;
                files.put(ContentUris.withAppendedId(collection,c.getLong(0)),name);
            }
        }catch(RuntimeException e){Log.i(TAG,"Gallery access unavailable");}
    }

    String tag(Uri uri){
        try(var asset=resolver.openAssetFileDescriptor(uri,"r")){
            if(asset==null)return "";
            try(FileInputStream input=asset.createInputStream()){
                return Mp4Tag.read(input.getChannel(),asset.getStartOffset(),asset.getDeclaredLength());
            }
        }catch(IOException|RuntimeException ex){return "";}
    }
}
