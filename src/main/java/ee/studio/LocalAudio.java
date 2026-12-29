package ee.studio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.*;
import android.net.Uri;
import android.util.Log;

import java.io.*;
import java.nio.ByteBuffer;

/** A local, transient audio-only view of the selected video. Never decodes its soundtrack. */
final class LocalAudio implements AutoCloseable {
    private static boolean cleaned;
    static synchronized void clearOldPlayback(Context c){
        if(cleaned)return;
        cleaned=true;
        // A killed process never receives onDestroy. Only remove this app's scratch tracks.
        File[] leftovers=c.getCacheDir().listFiles((dir,name)->
            name.startsWith("studio-playback-") && name.endsWith(".m4a"));
        if(leftovers!=null)for(File f:leftovers)f.delete();
    }
    final Uri source, playback;
    final String kind;
    final long durationUs;
    final boolean cardRemoved;
    private final File scratch;

    private LocalAudio(VideoLibrary.Match match,File file,long length,boolean trimmed){
        source=match.uri;
        playback=file==null?source:Uri.fromFile(file);
        kind=match.kind;
        durationUs=length;
        cardRemoved=trimmed;
        scratch=file;
    }

    static LocalAudio prepare(Context c,VideoLibrary.Match match)throws IOException{
        clearOldPlayback(c);
        MediaExtractor input=new MediaExtractor();
        File scratch=null;
        boolean success=false;
        try{
            if(!"content".equals(match.uri.getScheme()))throw new IOException("Expected local content");
            input.setDataSource(c,match.uri,null);
            MediaFormat aac=Export.select(input,"audio/mp4a-latm");
            long duration=aac.getLong(MediaFormat.KEY_DURATION,-1);
            if(duration<=0)throw new IOException("No audio duration");
            long videoUs=0;
            for(int i=0;i<input.getTrackCount();i++){
                MediaFormat f=input.getTrackFormat(i);
                if(f.getString(MediaFormat.KEY_MIME).startsWith("video/"))
                    videoUs=f.getLong(MediaFormat.KEY_DURATION,duration);
            }
            if(videoUs==0)return new LocalAudio(match,null,duration,false);
            long limit=cardStart(c,match,videoUs);
            boolean trim=limit>0 && limit<duration;
            if(!trim)limit=duration;
            scratch=File.createTempFile("studio-playback-",".m4a",c.getCacheDir());
            copyAudio(input,aac,limit,scratch);
            Log.i("Studio","Prepared "+match.kind+" audioUs="+duration+" limitUs="+limit+" cardRemoved="+trim);
            success=true;
            return new LocalAudio(match,scratch,limit,trim);
        }finally{
            input.release();
            if(!success && scratch!=null)scratch.delete();
        }
    }

    private static void copyAudio(MediaExtractor input,MediaFormat format,long limit,File out)throws IOException{
        MediaMuxer mux=new MediaMuxer(out.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        try{
            int index=mux.addTrack(format);
            mux.start();
            ByteBuffer bytes=ByteBuffer.allocateDirect(128*1024);
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            while(input.getSampleTrackIndex()!=-1 && input.getSampleTime()<0)input.advance();
            long start=input.getSampleTime(),written=0;
            while(input.getSampleTrackIndex()!=-1 && input.getSampleTime()-start<limit){
                if(Thread.currentThread().isInterrupted())throw new IOException("Cancelled");
                long n=input.getSampleSize();
                if(n<=0 || n>bytes.capacity() || (written+=n)>128L*1024*1024 ||
                   (input.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_ENCRYPTED)!=0)throw new IOException("Unsupported audio");
                bytes.clear();
                int size=input.readSampleData(bytes,0);
                if(size!=n)throw new IOException("Incomplete audio");
                info.set(0,size,input.getSampleTime()-start,MediaCodec.BUFFER_FLAG_KEY_FRAME);
                mux.writeSampleData(index,bytes,info);
                input.advance();
            }
            if(written==0)throw new IOException("No audio samples");
            mux.stop();
        }finally{mux.release();}
    }

    // Only remove a verified four-second end card on a post whose local and online IDs match.
    // Reject ambiguous cases: the post duration is rounded and by itself cannot locate a cut.
    private static long cardStart(Context c,VideoLibrary.Match match,long videoUs){
        long boundary=videoUs-4_000_000L, reported=match.postSeconds*1_000_000L;
        if(match.postSeconds<=0 || boundary<reported-80_000 || boundary>reported+1_080_000)return -1;
        try(MediaMetadataRetriever meta=new MediaMetadataRetriever()){
            meta.setDataSource(c,match.uri);
            if(!isCard(meta,boundary+160_000) || isCard(meta,boundary-160_000))return -1;
            return boundary;
        }catch(IOException|RuntimeException ex){return -1;}
    }
    private static boolean isCard(MediaMetadataRetriever meta,long at){
        Bitmap image=meta.getScaledFrameAtTime(at,MediaMetadataRetriever.OPTION_CLOSEST,36,64);
        if(image==null)throw new IllegalStateException("Frame missing");
        try{
            int navy=0,bright=0,area=image.getWidth()*image.getHeight();
            for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++){
                int p=image.getPixel(x,y);
                if(Math.abs(Color.red(p)-14)<7 && Math.abs(Color.green(p)-16)<7 &&
                   Math.abs(Color.blue(p)-25)<8)navy++;
                if(Color.red(p)>220 && Color.green(p)>220 && Color.blue(p)>220)bright++;
            }
            return navy>area*.86 && bright>area*.002;
        }finally{image.recycle();}
    }
    @Override public void close(){if(scratch!=null)scratch.delete();}
}
