package ee.studio;

import android.content.*;
import android.database.Cursor;
import android.media.*;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import java.io.IOException;
import java.nio.ByteBuffer;

/** Compare encoded payloads, frame for frame, entirely on the test device. */
final class VerifyOnPhone {
    static void check(Context c, Uri source,Uri playback,Uri export,long offsetUs,Bundle report)throws IOException{
        String name=displayName(c,export);
        if(!name.matches("Essence-[0-9]+-Final\\.mp4"))throw new IOException("Unexpected export");
        report.putString("pair",name.replace("-Final.mp4",""));
        Uri collection=MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
        Uri original;
        try(Cursor row=c.getContentResolver().query(collection,new String[]{"_id"},"_display_name=?",
            new String[]{name.replace("-Final.","-Original.")},null)){
            if(row==null || row.getCount()!=1 || !row.moveToFirst())throw new IOException("Missing original");
            original=ContentUris.withAppendedId(collection,row.getLong(0));
        }
        int frames=compare(c,original,export,"video/",0,"video",report);
        int play=compare(c,source,playback,"audio/mp4a-latm",0,"monitor",report);
        int saved=compare(c,source,export,"audio/mp4a-latm",offsetUs,"audio",report);
        if(play!=saved || frames==0 || saved==0)throw new IOException("Missing samples");
        report.putBoolean("exact_audio_and_video",true);
    }
    private static String displayName(Context c,Uri uri)throws IOException{
        try(Cursor row=c.getContentResolver().query(uri,new String[]{"_display_name"},null,null,null)){
            if(row==null || !row.moveToFirst())throw new IOException("Missing export");
            return row.getString(0);
        }
    }
    private static int compare(Context c, Uri input,Uri output,String mime,long offset,String key,Bundle report)throws IOException{
        MediaExtractor src=new MediaExtractor(), dst=new MediaExtractor();
        boolean video=mime.startsWith("video/");
        try{
            src.setDataSource(c,input,null);
            dst.setDataSource(c,output,null);
            Export.select(src,mime);
            MediaFormat fmt=Export.select(dst,mime);
            if(video){
                if(src.getTrackCount()!=1 || dst.getTrackCount()!=2)throw new IOException("Wrong track count");
                report.putString("size",fmt.getInteger(MediaFormat.KEY_WIDTH)+"x"+fmt.getInteger(MediaFormat.KEY_HEIGHT));
            }
            report.putLong(key+"_duration_us",fmt.getLong(MediaFormat.KEY_DURATION));
            ByteBuffer a=ByteBuffer.allocateDirect(video?4*1024*1024:128*1024);
            ByteBuffer b=ByteBuffer.allocateDirect(a.capacity());
            while(src.getSampleTrackIndex()!=-1 && src.getSampleTime()<0)src.advance();
            while(dst.getSampleTrackIndex()!=-1 && dst.getSampleTime()<0)dst.advance();
            long zero=src.getSampleTime(),maxDelta=0;
            int count=0;
            while(dst.getSampleTrackIndex()!=-1){
                if(src.getSampleTrackIndex()==-1 || src.getSampleSize()!=dst.getSampleSize())
                    throw new IOException(key+" size mismatch at "+count);
                a.clear();b.clear();
                int n=src.readSampleData(a,0);
                if(n<=0 || n!=dst.readSampleData(b,0))throw new IOException("Unreadable sample");
                a.position(0);a.limit(n);b.position(0);b.limit(n);
                if(!a.equals(b))throw new IOException(key+" payload changed at "+count);
                long delta=Math.abs(dst.getSampleTime()-(src.getSampleTime()-zero+offset));
                maxDelta=Math.max(maxDelta,delta);
                count++;
                src.advance();dst.advance();
            }
            if(video){
                if(src.getSampleTrackIndex()!=-1 && src.getSampleTime()-zero+1000<report.getLong("video_duration_us"))
                    throw new IOException("Video cut short");
                int omitted=0;
                while(src.getSampleTrackIndex()!=-1){omitted++;src.advance();}
                report.putInt("tail_frames_omitted",omitted);
            }
            report.putLong(key+"_max_pts_delta_us",maxDelta);
            report.putInt(key+"_identical_samples",count);
            if(maxDelta>1500)throw new IOException(key+" timestamp difference "+maxDelta);
            return count;
        }finally{src.release();dst.release();}
    }
}
