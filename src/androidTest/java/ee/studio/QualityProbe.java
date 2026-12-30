package ee.studio;

import android.content.Context;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.CamcorderProfile;
import android.media.MediaCodecList;
import android.media.MediaRecorder;
import android.os.Build;
import android.util.Size;
import androidx.annotation.OptIn;
import androidx.camera.camera2.interop.Camera2CameraInfo;
import androidx.camera.camera2.interop.ExperimentalCamera2Interop;
import androidx.camera.core.DynamicRange;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.video.Recorder;
import java.util.concurrent.TimeUnit;

/** Public video capabilities only. No use cases are bound and no camera is opened. */
@OptIn(markerClass=ExperimentalCamera2Interop.class)
final class QualityProbe {
 private static final Size UHD=new Size(3840,2160), EIGHT_K=new Size(7680,4320);

 static String inspect(Context context){
  StringBuilder out=new StringBuilder();
  try{
   var manager=context.getSystemService(CameraManager.class);
   for(String id:manager.getCameraIdList()){
    var info=manager.getCameraCharacteristics(id);
    var map=info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
    out.append("\nID ").append(id).append(" facing=").append(info.get(CameraCharacteristics.LENS_FACING));
    if(map!=null){
     out.append(" recorder=").append(sizes(map.getOutputSizes(MediaRecorder.class)));
     out.append(" private=").append(sizes(map.getOutputSizes(ImageFormat.PRIVATE)));
     Size[] recorder=map.getOutputSizes(MediaRecorder.class);
     if(recorder!=null)for(Size s:recorder){
      if(!s.equals(UHD) && !s.equals(EIGHT_K))continue;
      long ns=map.getOutputMinFrameDuration(MediaRecorder.class,s);
      if(ns>0)out.append(" ").append(s).append("@").append(Math.round(1e9/ns));
     }
    }
    if(Build.VERSION.SDK_INT>=31){
     for(int q:new int[]{CamcorderProfile.QUALITY_2160P,CamcorderProfile.QUALITY_8KUHD}){
      var profiles=CamcorderProfile.getAll(id,q);
      out.append(q==CamcorderProfile.QUALITY_2160P?" UHD=":" 8K=");
      if(profiles==null)out.append("none");
      else for(var p:profiles.getVideoProfiles()){
       out.append(p.getWidth()).append('x').append(p.getHeight()).append('@').append(p.getFrameRate())
          .append('/').append(p.getMediaType()).append(' ');
      }
     }
    }
   }
   for(var codec:new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()){
    if(!codec.isEncoder() || !codec.isHardwareAccelerated() || codec.isAlias())continue;
    for(String type:codec.getSupportedTypes()){
     if(!type.equals("video/avc") && !type.equals("video/hevc"))continue;
     var caps=codec.getCapabilitiesForType(type).getVideoCapabilities();
     out.append("\n").append(codec.getName()).append(" ").append(type)
        .append(" UHD30=").append(caps.areSizeAndRateSupported(3840,2160,30))
        .append(" 8K24=").append(caps.areSizeAndRateSupported(7680,4320,24));
    }
   }
   var provider=ProcessCameraProvider.getInstance(context).get(10,TimeUnit.SECONDS);
   for(var info:provider.getAvailableCameraInfos()){
    out.append("\nCameraX ").append(Camera2CameraInfo.from(info).getCameraId());
    for(int source:new int[]{Recorder.VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE,
                              Recorder.VIDEO_CAPABILITIES_SOURCE_CODEC_CAPABILITIES}){
     out.append(source==Recorder.VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE?" profiles=":" codecs=");
     var caps=Recorder.getVideoCapabilities(info,source);
     for(var quality:caps.getSupportedQualities(DynamicRange.SDR)){
      out.append(CameraSetup.name(quality)).append(' ');
     }
    }
   }
  }catch(InterruptedException interrupted){
   Thread.currentThread().interrupt();
   out.append(" interrupted");
  }catch(Exception unavailable){
   out.append(" probe failed: ").append(unavailable);
  }
  return out.toString();
 }

 private static String sizes(Size[] outputs){
  if(outputs==null)return "none";
  Size largest=null;
  boolean uhd=false,eight=false;
  for(Size size:outputs){
   if(largest==null || size.getWidth()>largest.getWidth())largest=size;
   uhd|=size.equals(UHD);
   eight|=size.equals(EIGHT_K);
  }
  return "[widest="+largest+",UHD="+uhd+",8K="+eight+"]";
 }
}
