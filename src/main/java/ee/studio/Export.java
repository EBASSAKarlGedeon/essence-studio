package ee.studio;
import android.content.*;
import android.media.*;
import android.net.Uri;
import android.provider.MediaStore;
import java.io.*;
import java.nio.ByteBuffer;

final class Export {
 static MediaFormat select(MediaExtractor source,String prefix)throws IOException{
  for(int i=0;i<source.getTrackCount();i++){
   MediaFormat f=source.getTrackFormat(i);
   if(f.getString(MediaFormat.KEY_MIME).startsWith(prefix)){
    source.selectTrack(i);
    return f;
   }
  }
  throw new IOException("Missing "+prefix);
 }
 static Uri save(Context context,Uri original,Uri audio,String name,long offsetUs)throws IOException{
  ContentResolver resolver=context.getContentResolver();
  ContentValues values=new ContentValues();
  values.put(MediaStore.MediaColumns.RELATIVE_PATH,"Movies/Earth Essence");
  values.put(MediaStore.MediaColumns.DISPLAY_NAME,name+"-Final.mp4");
  values.put(MediaStore.MediaColumns.MIME_TYPE,"video/mp4");
  values.put(MediaStore.MediaColumns.IS_PENDING,1);
  Uri out=resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,values);
  if(out==null)throw new IOException("Storage");
  boolean complete=false;
  MediaExtractor v=new MediaExtractor(),a=new MediaExtractor();
  try{
   v.setDataSource(context,original,null);
   a.setDataSource(context,audio,null);
   MediaFormat video=select(v,"video/"), sound=select(a,"audio/mp4a-latm");
   long originalUs=video.getLong(MediaFormat.KEY_DURATION);
   long audioUs=sound.getLong(MediaFormat.KEY_DURATION,-1);
   // Preserve the entire camera original. End the publishable cut at the last sound sample.
   long duration=audioUs>0?Math.min(originalUs,offsetUs+audioUs):originalUs;
   try(var fd=resolver.openFileDescriptor(out,"rw")){
    MediaMuxer mux=new MediaMuxer(fd.getFileDescriptor(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
    try{
     mux.setOrientationHint(video.getInteger(MediaFormat.KEY_ROTATION,0));
     int vi=mux.addTrack(video),ai=mux.addTrack(sound);
     mux.start();
     ByteBuffer buf=ByteBuffer.allocateDirect(1024*1024);
     MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
     // Negative AAC priming samples precede presentation time zero.
     while(a.getSampleTrackIndex()!=-1 && a.getSampleTime()<0)a.advance();
     long vs=v.getSampleTime(),as=a.getSampleTime();
     if(v.getSampleTrackIndex()==-1 || a.getSampleTrackIndex()==-1 || offsetUs>=duration)
      throw new IOException("Missing samples: video="+vs+" audio="+as+" offset="+offsetUs);
     as-=offsetUs;
     long lastVideo=-1,lastAudio=-1;
     while(true){
      long vt=v.getSampleTime(),at=a.getSampleTime();
      boolean hasAudio=a.getSampleTrackIndex()!=-1&&at-as<duration;
      boolean hasVideo=v.getSampleTrackIndex()!=-1&&vt-vs<duration;
      if(!hasVideo&&!hasAudio)break;
      boolean isVideo=!hasAudio||(hasVideo&&vt-vs<=at-as);
      MediaExtractor input=isVideo?v:a;
      long size=input.getSampleSize();
      if(size<0||size>32*1024*1024)throw new IOException("Bad sample");
      if(size>buf.capacity())buf=ByteBuffer.allocateDirect((int)size);
      buf.clear();
      int bytes=input.readSampleData(buf,0);
      if(bytes<0)throw new IOException("Read failed");
      info.set(0,bytes,isVideo?vt-vs:at-as,
       (input.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_SYNC)!=0?MediaCodec.BUFFER_FLAG_KEY_FRAME:0);
      mux.writeSampleData(isVideo?vi:ai,buf,info);
      if(isVideo)lastVideo=vt-vs;else lastAudio=at-as;
      input.advance();
     }
     if(lastVideo<0 || lastAudio<0)throw new IOException("Empty export");
     // Specify the final frame's presentation interval, including partial frame durations.
     if(duration>lastVideo && duration-lastVideo<150000){
      info.set(0,0,duration,MediaCodec.BUFFER_FLAG_END_OF_STREAM);
      buf.clear();
      mux.writeSampleData(vi,buf,info);
     }
     if(duration>lastAudio && duration-lastAudio<80000){
      info.set(0,0,duration,MediaCodec.BUFFER_FLAG_END_OF_STREAM);
      buf.clear();
      mux.writeSampleData(ai,buf,info);
     }
     mux.stop();
    }finally{mux.release();}
   }
   values.clear();
   values.put(MediaStore.MediaColumns.IS_PENDING,0);
   if(resolver.update(out,values,null,null)!=1)throw new IOException("Publish failed");
   complete=true;
   return out;
  }finally{
   v.release();a.release();
   if(!complete)resolver.delete(out,null,null);
  }
 }
}

