package ee.studio;

import android.content.Context;
import android.media.*;
import android.net.Uri;
import android.util.Log;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;

/**
 * The shared TikTok link's own sound. A short MP3 prefix is cached for playback
 * (MediaPlayer, so the existing offset measurement applies) and the used part is
 * transcoded to AAC in MP4 for the existing Export merge engine.
 */
final class LinkAudio implements AutoCloseable {
    private static final int PREFIX=4*1024*1024; // ~4 minutes of 128 kbps MP3

    final String canonical;
    final String url;
    final long durationUs;
    private final File mp3;
    private File aac;
    private long aacUs;

    private LinkAudio(String canonical,String url,long durationUs,File mp3){
        this.canonical=canonical;this.url=url;this.durationUs=durationUs;this.mp3=mp3;
    }

    static LinkAudio prepare(Context c,String canonical,String url,long durationUs)throws IOException{
        File dir=new File(c.getCacheDir(),"link");
        if(!dir.isDirectory() && !dir.mkdirs())throw new IOException("Cache");
        String id=SoundLink.id(canonical);
        if(id.isEmpty())id=Integer.toHexString(canonical.hashCode());
        File mp3=new File(dir,"studio-link-"+id+".mp3");
        if(!mp3.isFile() || mp3.length()<4096){
            File[] old=dir.listFiles((d,n)->
                (n.startsWith("studio-link-") && !n.equals(mp3.getName())) || n.startsWith("studio-aac-"));
            if(old!=null)for(File f:old)f.delete();
            download(url,mp3,PREFIX);
        }
        return new LinkAudio(canonical,url,durationUs,mp3);
    }

    Uri playback(){return Uri.fromFile(mp3);}
    long playbackBytes(){return mp3.length();}
    File aacFile(){return aac;}
    long aacDurationUs(){return aacUs;}

    /** Produce an AAC/MP4 copy covering at least neededUs from the start of the sound. */
    synchronized File ensureAac(long neededUs)throws IOException{
        long target=neededUs+350_000L;
        if(durationUs>0)target=Math.min(target,durationUs);
        if(aac!=null && aac.isFile() && aacUs>=target)return aac;
        File out=new File(mp3.getParentFile(),mp3.getName().replace(".mp3",".m4a"));
        File tmp=File.createTempFile("studio-aac-",".m4a",mp3.getParentFile());
        try{
            long got=transcode(mp3,target,tmp);
            if(out.isFile())out.delete();
            if(!tmp.renameTo(out))throw new IOException("AAC cache");
            aac=out;aacUs=got;
            Log.i("Studio","Link AAC durationUs="+got+" targetUs="+target);
            return aac;
        }finally{
            if(tmp.isFile())tmp.delete();
        }
    }

    @Override public void close(){
        if(aac!=null){aac.delete();aac=null;}
        if(mp3!=null && mp3.isFile())mp3.delete();
    }

    private static void download(String url,File out,int maxBytes)throws IOException{
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        File tmp=File.createTempFile("studio-link-",".part",out.getParentFile());
        boolean ok=false;
        try{
            c.setInstanceFollowRedirects(true);
            c.setConnectTimeout(6000);
            c.setReadTimeout(12000);
            c.setUseCaches(false);
            c.setRequestProperty("Range","bytes=0-"+(maxBytes-1));
            c.setRequestProperty("User-Agent","Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36");
            int code=c.getResponseCode();
            if(code!=200 && code!=206)throw new IOException("Audio HTTP "+code);
            long length=c.getContentLengthLong();
            long limit=maxBytes;
            if(code==200 && length>0 && length<maxBytes)limit=length;
            long written=0;
            try(InputStream in=c.getInputStream();OutputStream os=new FileOutputStream(tmp)){
                byte[] buf=new byte[64*1024];
                while(written<limit){
                    if(Thread.currentThread().isInterrupted())throw new IOException("Cancelled");
                    int n=in.read(buf,0,(int)Math.min(buf.length,limit-written));
                    if(n<0)break;
                    os.write(buf,0,n);written+=n;
                }
            }
            if(written<4096)throw new IOException("Audio empty");
            if(out.isFile())out.delete();
            if(!tmp.renameTo(out))throw new IOException("Audio cache");
            ok=true;
            Log.i("Studio","Link audio downloaded bytes="+written);
        }finally{
            c.disconnect();
            if(!ok)tmp.delete();
        }
    }

    private static final class Pcm { byte[] data; long pts; int off; boolean eos; }

    private static long transcode(File in,long limitUs,File out)throws IOException{
        MediaExtractor ex=new MediaExtractor();
        MediaCodec dec=null,enc=null;
        MediaMuxer mux=null;
        boolean started=false;
        try{
            ex.setDataSource(in.getAbsolutePath());
            int track=-1;MediaFormat format=null;
            for(int i=0;i<ex.getTrackCount();i++){
                MediaFormat f=ex.getTrackFormat(i);
                String m=f.getString(MediaFormat.KEY_MIME);
                if(m!=null && m.startsWith("audio/")){track=i;format=f;break;}
            }
            if(track<0 || format==null)throw new IOException("No audio");
            ex.selectTrack(track);
            String mime=format.getString(MediaFormat.KEY_MIME);
            int rate=format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int channels=format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            dec=MediaCodec.createDecoderByType(mime);
            dec.configure(format,null,null,0);
            MediaFormat target=MediaFormat.createAudioFormat("audio/mp4a-latm",rate,channels);
            target.setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            target.setInteger(MediaFormat.KEY_BIT_RATE,128000);
            target.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,16384);
            enc=MediaCodec.createEncoderByType("audio/mp4a-latm");
            enc.configure(target,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);
            mux=new MediaMuxer(out.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            dec.start();enc.start();
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            ArrayDeque<Pcm> pending=new ArrayDeque<>();
            boolean inputDone=false,decDone=false,encDone=false;
            int muxTrack=-1;
            long lastPts=0;
            while(!encDone){
                boolean progressed=false;
                if(!inputDone){
                    int idx=dec.dequeueInputBuffer(10000);
                    if(idx>=0){
                        ByteBuffer buf=dec.getInputBuffer(idx);buf.clear();
                        int size=ex.readSampleData(buf,0);
                        long pts=ex.getSampleTime();
                        if(size<0 || pts<0 || (limitUs>0 && pts>=limitUs)){
                            dec.queueInputBuffer(idx,0,0,Math.max(0,pts),MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone=true;
                        }else{
                            dec.queueInputBuffer(idx,0,size,pts,0);
                            ex.advance();
                        }
                        progressed=true;
                    }
                }
                if(!decDone){
                    int idx=dec.dequeueOutputBuffer(info,10000);
                    if(idx>=0){
                        ByteBuffer buf=dec.getOutputBuffer(idx);
                        boolean eos=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;
                        if(info.size>0 && (info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){
                            byte[] copy=new byte[info.size];
                            buf.position(info.offset);buf.limit(info.offset+info.size);
                            buf.get(copy);
                            Pcm p=new Pcm();p.data=copy;p.pts=info.presentationTimeUs;
                            pending.add(p);
                        }
                        dec.releaseOutputBuffer(idx,false);
                        if(eos){decDone=true;Pcm end=new Pcm();end.eos=true;end.pts=info.presentationTimeUs;pending.add(end);}
                        progressed=true;
                    }else if(idx==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                        progressed=true;
                    }
                }
                while(!pending.isEmpty()){
                    int idx=enc.dequeueInputBuffer(0);
                    if(idx<0)break;
                    Pcm p=pending.poll();
                    ByteBuffer buf=enc.getInputBuffer(idx);buf.clear();
                    if(p.eos){
                        enc.queueInputBuffer(idx,0,0,Math.max(0,p.pts),MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                    }else{
                        int n=Math.min(p.data.length-p.off,buf.capacity());
                        buf.put(p.data,p.off,n);
                        enc.queueInputBuffer(idx,0,n,p.pts,0);
                        p.off+=n;
                        if(p.off<p.data.length){
                            p.pts+=n/2/channels*1_000_000L/rate;
                            pending.addFirst(p);
                        }
                    }
                    progressed=true;
                }
                int idx=enc.dequeueOutputBuffer(info,10000);
                if(idx==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                    if(started)throw new IOException("Encoder format changed");
                    muxTrack=mux.addTrack(enc.getOutputFormat());
                    mux.start();started=true;
                    progressed=true;
                }else if(idx>=0){
                    ByteBuffer buf=enc.getOutputBuffer(idx);
                    boolean eos=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;
                    if((info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)!=0)info.size=0;
                    if(info.size>0 && started){
                        buf.position(info.offset);buf.limit(info.offset+info.size);
                        mux.writeSampleData(muxTrack,buf,info);
                        lastPts=info.presentationTimeUs;
                    }
                    enc.releaseOutputBuffer(idx,false);
                    if(eos)encDone=true;
                    progressed=true;
                }
                if(!progressed)try{Thread.sleep(2);}catch(InterruptedException e){throw new IOException("Cancelled");}
            }
            if(!started)throw new IOException("No AAC output");
            mux.stop();
            return lastPts;
        }finally{
            if(dec!=null){try{dec.stop();}catch(Exception ignored){}dec.release();}
            if(enc!=null){try{enc.stop();}catch(Exception ignored){}enc.release();}
            if(mux!=null){try{mux.release();}catch(Exception ignored){}}
            ex.release();
        }
    }
}
