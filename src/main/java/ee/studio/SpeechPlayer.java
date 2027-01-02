package ee.studio;

import android.os.SystemClock;
import android.view.*;
import android.webkit.*;
import android.widget.FrameLayout;
import org.json.JSONObject;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

// Reviewed speech-only posts. The embed owns all media and exposes playback events only.
final class SpeechPlayer {

 static boolean accepts(String canonical){
  return canonical.contains("/video/") && !SoundLink.id(canonical).isEmpty();
 }
 final Studio host;
 final WebView web;
 boolean ready,active,closed,playing;
 long position,deadline;
 int generation;
 SpeechPlayer(Studio s,String canonical){
  if(!accepts(canonical))throw new IllegalArgumentException();
  String id=SoundLink.id(canonical);
  host=s;
  web=new WebView(s);
  web.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
  web.setFocusable(false);
  web.setClickable(false);
  WebSettings settings=web.getSettings();
  settings.setJavaScriptEnabled(true);
  settings.setMediaPlaybackRequiresUserGesture(false);
  settings.setAllowFileAccess(false);
  settings.setAllowContentAccess(false);
  settings.setDomStorageEnabled(true);
  web.setWebViewClient(new WebViewClient(){
   public void onReceivedHttpError(WebView view,WebResourceRequest r,WebResourceResponse response){
    android.util.Log.w("Studio","HTTP "+response.getStatusCode()+" "+r.getUrl().getHost());
   }
   public void onReceivedError(WebView view,WebResourceRequest r,WebResourceError e){
    android.util.Log.w("Studio","Web "+e.getErrorCode()+" "+r.getUrl().getHost());
   }
   public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest request){
    return request.isForMainFrame() || !"https".equals(request.getUrl().getScheme());
   }
  });
  ((FrameLayout)s.view.getParent()).addView(web,0,new FrameLayout.LayoutParams(-1,-1));
  web.setBackgroundColor(0xff000000);
  deadline=SystemClock.elapsedRealtime()+18000;
  if(WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)){
   WebViewCompat.addDocumentStartJavaScript(web,"""
    (()=>{
     if(!location.pathname.startsWith('/player/v1/POST')||parent===window)return;
     const host='https://appassets.androidplatform.net';
     let active=false,err=0;
     function report(){
      const v=document.querySelector('video');
      if(!v){parent.postMessage({studio:true,ready:false,button:!!document.querySelector("button")},host);return;}
      if(!active && !v.paused){v.pause();v.currentTime=0}
      parent.postMessage({studio:true,ready:true,t:Math.round(v.currentTime*1000),
       mode:v.ended?0:v.paused?2:1,muted:v.muted||v.volume===0,
       error:err||v.error?.code||0,duration:v.duration},host);
     }
     window.addEventListener('message',e=>{
      if(e.origin!==host||e.source!==parent||!e.data?.studio)return;
      const v=document.querySelector('video');if(!v)return;
      if(e.data.command==='start'){
       active=true;err=0;
       v.muted=false;if(v.paused){v.play().catch(()=>{err=3001;report()})}
      }else if(e.data.command==='stop'){active=false;v.pause();v.currentTime=0}
     });
     setInterval(report,200);
    })()
    """.replace("POST",id),java.util.Collections.singleton("https://www.tiktok.com"));
  }
  String page="""
   <!doctype html><link rel="icon" href="data:,"><style>iframe{border:none;pointer-events:none}</style>
   <script>
   const originTT="https://www.tiktok.com";
   const frame=()=>document.querySelector("iframe").contentWindow;
   window.state={ready:false,mode:-1,t:0,muted:true};
   function send(type,value){frame().postMessage({'x-tiktok-player':true,type,value},originTT)}
   function command(command){frame().postMessage({studio:true,command},originTT)}
   function startCue(){
    state.t=0;state.mode=-1;command('start');send('unMute');send('play');
    window.fallback=setTimeout(()=>command('start'),400);
   }
   function stopCue(){clearTimeout(window.fallback);send('pause');send('seekTo',0);command('stop')}
   window.addEventListener('message',e=>{
    if(e.origin!==originTT||e.source!==frame())return;
    const d=e.data;
    if(d?.studio===true){window.state=d;return}
    if(!d?.['x-tiktok-player'])return;
    const v=d.value;
    switch(d.type){
     case 'onPlayerReady':state.ready=true;break;
     case 'onStateChange':state.mode=Number(v);break;
     case 'onCurrentTime':state.t=Math.round(v.currentTime*1000);break;
     case 'onMute':state.muted=v;break;
     case 'onPlayerError':state.error=Number(v?.errorCode)||-1;break;
    }
   });
   </script>
   <iframe width="320" height="568" allow="autoplay" src="https://www.tiktok.com/player/v1/POST?controls=0&loop=0&autoplay=1&muted=1&rel=0"></iframe>
   """.replace("POST",id);
  web.loadDataWithBaseURL("https://appassets.androidplatform.net/",page,"text/html","utf-8",null);
  poll();
 }
 void poll(){
  if(closed)return;
  int token=generation;
  web.evaluateJavascript("window.state",raw->{
   if(closed)return;
   if(token==generation)try{
    JSONObject o=new JSONObject(raw);
    int error=o.optInt("error"), mode=o.optInt("mode",-1);
    if(error!=0){fail("player "+error);return;}
    if(!ready && o.optBoolean("ready")){
     android.util.Log.i("Studio","Loaded "+raw);ready=true;host.searching=false;host.reset("TikTok · voix témoin · vidéo sans son");
     android.util.Log.i("Studio","Embed ready");
    }
    if(active){
     long t=o.optLong("t");
     if(mode==1 && t>position && !o.optBoolean("muted")){
      if(!playing)android.util.Log.i("Studio","Embed advancing ms="+t);
      playing=true; position=t;deadline=SystemClock.elapsedRealtime()+5000;
      host.status.setText("Enregistrement · TikTok "+t/1000+" s");
     }
     if(mode==0 && playing){if(host.limitUs>0)start();else{host.playbackEnded=true;host.stop();}}
    }
   }catch(Exception ignored){}
   if((!ready||active)&&SystemClock.elapsedRealtime()>deadline){
    android.util.Log.w("Studio","Embed timeout "+raw);
    fail("timeout");return;
   }
   if(!closed)web.postDelayed(this::poll,active?100:300);
  });
 }
 void start(){
  generation++;active=true;playing=false;position=0;deadline=SystemClock.elapsedRealtime()+8000;
  web.evaluateJavascript("startCue()",null);
 }
 void pause(){
  if(closed||!active)return;
  generation++;active=false;
  web.evaluateJavascript("stopCue()",null);
 }
 void fail(String why){
  android.util.Log.w("Studio","Embed failed "+why);
  host.searching=false;
  if(host.recording!=null)host.stop();
  close();
  if(host.recording==null)host.reset("Lecture TikTok indisponible · réessayer");
 }
 void close(){
  if(closed)return;
  closed=true;
  ((ViewGroup)web.getParent()).removeView(web);web.destroy();
 }
}
