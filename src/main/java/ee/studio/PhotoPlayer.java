package ee.studio;

import android.os.SystemClock;
import android.view.*;
import android.webkit.*;
import android.widget.FrameLayout;
import org.json.JSONObject;

/** Plays the public soundtrack of a TikTok photo post inside a hidden WebView. */
final class PhotoPlayer {
    static boolean accepts(String canonical){
        return SoundLink.isPhoto(canonical);
    }

    final Studio host;
    final WebView web;
    boolean ready,active,closed,playing;
    long position,deadline;
    int generation;

    PhotoPlayer(Studio s,String canonical,String audioUrl){
        if(!accepts(canonical) || audioUrl==null || audioUrl.isEmpty())
            throw new IllegalArgumentException();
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
        web.setWebViewClient(new WebViewClient(){
            public void onReceivedHttpError(WebView view,WebResourceRequest r,WebResourceResponse response){
                android.util.Log.w("Studio","Photo audio HTTP "+response.getStatusCode()+" "+r.getUrl().getHost());
            }
            public void onReceivedError(WebView view,WebResourceRequest r,WebResourceError e){
                android.util.Log.w("Studio","Photo audio web "+e.getErrorCode()+" "+r.getUrl().getHost());
            }
            public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest request){
                return request.isForMainFrame() || !"https".equals(request.getUrl().getScheme());
            }
        });
        ((FrameLayout)s.view.getParent()).addView(web,0,new FrameLayout.LayoutParams(-1,-1));
        web.setBackgroundColor(0xff000000);
        deadline=SystemClock.elapsedRealtime()+18000;

        String source=JSONObject.quote(audioUrl)
            .replace("<","\\u003c").replace(">","\\u003e").replace("&","\\u0026");
        String page="""
            <!doctype html><meta name="viewport" content="width=device-width,initial-scale=1">
            <link rel="icon" href="data:,"><style>body{margin:0;background:#000}</style>
            <audio id="audio" preload="auto" playsinline></audio>
            <script>
            const audio=document.getElementById('audio');
            const source=SOURCE;
            window.state={ready:false,mode:-1,t:0,error:0,duration:0,muted:false};
            function report(){
             state.t=Math.round(audio.currentTime*1000);
             state.mode=audio.ended?0:audio.paused?2:1;
             state.duration=Number.isFinite(audio.duration)?audio.duration:0;
             state.muted=audio.muted||audio.volume===0;
             if(audio.error)state.error=audio.error.code||1;
            }
            audio.addEventListener('loadedmetadata',()=>{state.ready=true;report()});
            audio.addEventListener('canplay',()=>{state.ready=true;report()});
            audio.addEventListener('error',()=>{state.error=audio.error?.code||1;report()});
            audio.src=source;
            audio.load();
            function startCue(){
             state.error=0;state.mode=1;audio.pause();audio.currentTime=0;
             audio.muted=false;audio.play().catch(()=>{state.error=3001;report()});
            }
            function stopCue(){
             audio.pause();try{audio.currentTime=0}catch(e){};state.mode=2;report();
            }
            setInterval(report,100);
            </script>
            """.replace("SOURCE",source);
        web.loadDataWithBaseURL("https://www.tiktok.com/",page,"text/html","utf-8",null);
        poll();
    }

    void poll(){
        if(closed)return;
        int token=generation;
        web.evaluateJavascript("window.state",raw->{
            if(closed)return;
            if(token==generation)try{
                JSONObject o=new JSONObject(raw);
                int error=o.optInt("error"),mode=o.optInt("mode",-1);
                if(error!=0){fail("audio "+error);return;}
                if(!ready && o.optBoolean("ready")){
                    android.util.Log.i("Studio","Photo audio loaded "+raw);
                    ready=true;host.searching=false;
                    host.reset("TikTok · son du post photo · vidéo sans son");
                }
                if(active){
                    long t=o.optLong("t");
                    if(mode==1 && t>position && !o.optBoolean("muted")){
                        if(!playing)android.util.Log.i("Studio","Photo audio advancing ms="+t);
                        playing=true;position=t;
                        deadline=SystemClock.elapsedRealtime()+5000;
                        host.status.setText("Enregistrement · TikTok "+t/1000+" s");
                    }
                    if(mode==0 && playing){if(host.limitUs>0)start();else{host.playbackEnded=true;host.stop();}}
                }
            }catch(Exception ignored){}
            if((!ready||active)&&SystemClock.elapsedRealtime()>deadline){
                android.util.Log.w("Studio","Photo audio timeout "+raw);
                fail("timeout");return;
            }
            if(!closed)web.postDelayed(this::poll,active?100:300);
        });
    }

    void start(){
        generation++;active=true;playing=false;position=0;
        deadline=SystemClock.elapsedRealtime()+8000;
        web.evaluateJavascript("startCue()",null);
    }

    void pause(){
        if(closed||!active)return;
        generation++;active=false;
        web.evaluateJavascript("stopCue()",null);
    }

    void fail(String why){
        android.util.Log.w("Studio","Photo audio failed "+why);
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
