package ee.studio;
import android.content.*;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import androidx.activity.ComponentActivity;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.camera.core.*;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.video.*;
import androidx.camera.view.PreviewView;

public class Studio extends ComponentActivity {
 PreviewView view;
 TextView status,count;
 Button action,choose,review,sound,gallery;
 SharedPreferences prefs;
 String link;
 SpeechPlayer speech;
 PhotoPlayer photo;
 LocalAudio audio;
 LinkAudio linkAudio;
 Thread lookupThread;
 boolean searching;
 final androidx.activity.result.ActivityResultLauncher<String[]> videos=
  registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result->{
   if(VideoLibrary.galleryAllowed(this))lookup();
   else reset("Accès refusé · partagez la vidéo depuis Galerie");
  });
 VideoCapture<Recorder> camera;
 Recording recording;
 MediaPlayer player;
 long offsetUs, targetUs, startupUs;
 boolean playbackEnded;
 CountDownTimer timer;
 boolean busy,exporting;
 final String permission=android.Manifest.permission.CAMERA;
 String track;
 int revision;
 final androidx.activity.result.ActivityResultLauncher<Uri> picker=
  registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), uri->{
   if(uri==null)return;
   try{
    getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);
    prefs.edit().putString("library",uri.toString()).apply();
    lookup();
   }catch(Exception e){reset("Accès refusé · vérifiez le dossier");}
  });
 void discardAudio(){
  if(speech!=null){speech.close();speech=null;}
  if(photo!=null){photo.close();photo=null;}
  if(audio!=null)audio.close();
  audio=null;
  // The export thread may still be reading the link sound's AAC copy.
  if(!exporting && linkAudio!=null){linkAudio.close();linkAudio=null;}
  track=null;
 }
 void lookup(){
  int token=++revision;
  if(lookupThread!=null)lookupThread.interrupt();
  discardAudio();
  searching=false;
  if(Intent.ACTION_MAIN.equals(getIntent().getAction())){
   track="android.resource://"+getPackageName()+"/"+R.raw.testtone;
   reset("Essai caméra · 8 bips · pour une vidéo, ouvrez depuis TikTok");
   return;
  }
  searching=true;
  reset("Recherche de la vidéo partagée…");
  Intent shared=getIntent();
  SharedPreferences settings=prefs;
  Context app=getApplicationContext();
  lookupThread=new Thread(()->{
   LocalAudio loaded=null;
   LinkAudio linked=null;
   boolean keepLink=false;
   String label=null;
   try{
    String canonical="";
    if(!link.isEmpty() && !shared.hasExtra(Intent.EXTRA_STREAM)){
     canonical=link;
     try{canonical=PostMetadata.resolve(link);}catch(java.io.IOException ignored){}
    }
    if(Thread.currentThread().isInterrupted())return;
    // 1. A local copy already on the phone keeps the bit-exact merge.
    if(canonical.isEmpty() || !PhotoPlayer.accepts(canonical)){
     try{
      VideoLibrary.Match match=new VideoLibrary(app,settings).find(shared,link);
      if(Thread.currentThread().isInterrupted())return;
      loaded=LocalAudio.prepare(app,match);
      String from="metadata".equals(match.kind)?"Vidéo TikTok reconnue":
       "attachment".equals(match.kind)?"Vidéo partagée":"Son prêt";
      label=from+" · "+Math.round(loaded.durationUs/1_000_000.0)+" s · 2 vidéos";
      android.util.Log.i("Studio","Ready source="+match.kind+" durationUs="+loaded.durationUs);
     }catch(VideoLibrary.Unavailable ex){
      if(canonical.isEmpty())throw ex;
     }
    }
    // 2. Link only: take the sound from the post itself and feed the same merge engine.
    if(loaded==null && !canonical.isEmpty()){
     final String resolved=canonical;
     PostMetadata.Identity identity;
     try{identity=PostMetadata.identity(resolved);}
     catch(java.io.IOException ex){
      throw new VideoLibrary.Unavailable("Lien non vérifié · réessayez ou partagez la vidéo depuis Galerie");
     }
     if(identity.playUrl.isEmpty()){
      if(SpeechPlayer.accepts(resolved)){
       runOnUiThread(()->{
        if(token!=revision||isDestroyed()||isFinishing())return;
        status.setText("Chargement TikTok…");
        speech=new SpeechPlayer(this,resolved);
       });
       return;
      }
      throw new VideoLibrary.Unavailable("Lien non vérifié · réessayez ou partagez la vidéo depuis Galerie");
     }
     linked=LinkAudio.prepare(app,resolved,identity.playUrl,identity.audioSeconds*1_000_000L);
     if(Thread.currentThread().isInterrupted()){linked.close();linked=null;return;}
     keepLink=true;
     label="Son TikTok · 2 vidéos";
     android.util.Log.i("Studio","Ready source=link audioSeconds="+identity.audioSeconds);
    }
   }catch(VideoLibrary.Unavailable ex){label=ex.getMessage();}
   catch(Exception ex){
    android.util.Log.w("Studio","Source check failed: "+ex.getClass().getSimpleName());
    label="Audio illisible · réessayez avec le lien TikTok";
   }
   if(linked!=null && !keepLink){linked.close();linked=null;}
   LocalAudio ready=loaded;
   LinkAudio sound=linked;
   String message=label==null?"Son indisponible · réessayez":label;
   runOnUiThread(()->{
    if(token!=revision || isDestroyed() || isFinishing() || busy){
     if(ready!=null)ready.close();
     if(sound!=null)sound.close();
     return;
    }
    searching=false;
    audio=ready;
    linkAudio=sound;
    if(audio!=null)track=audio.playback.toString();
    else if(sound!=null)track=sound.playback().toString();
    reset(message);
   });
  },"Local video lookup");
  lookupThread.start();
 }
 Button button(LinearLayout row,String label,View.OnClickListener callback){
  Button b=new Button(this);
  b.setText(label); b.setAllCaps(false); b.setOnClickListener(callback);
  row.addView(b,new LinearLayout.LayoutParams(0,-2,1));
  return b;
 }
 public void onCreate(Bundle state){
  super.onCreate(state);
  prefs=getPreferences(0);
  link=Intent.ACTION_SEND.equals(getIntent().getAction())?VideoLibrary.sharedText(getIntent()):"";
  android.util.Log.i("Studio","Launch type="+getIntent().getType()+" postLink="+!link.isEmpty()
    +" stream="+getIntent().hasExtra(Intent.EXTRA_STREAM));
  FrameLayout root=new FrameLayout(this);
  view=new PreviewView(this);
  view.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
  view.setBackgroundColor(0xff000000);
  view.setScaleType(PreviewView.ScaleType.FILL_CENTER);
  root.addView(view);
  count=new TextView(this); count.setGravity(Gravity.CENTER); count.setTextSize(82);
  count.setTextColor(-1);count.setShadowLayer(8,0,2,0xff000000);root.addView(count);
  LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
  panel.setBackgroundColor(0xda103c34);
  status=new TextView(this);status.setGravity(17);status.setTextSize(17);status.setTextColor(-1);
  panel.addView(status);
  LinearLayout row=new LinearLayout(this);panel.addView(row);
  gallery=button(row,"Galerie",v->videos.launch(VideoLibrary.permissions()));
  choose=button(row,"Dossier",v->picker.launch(null));
  sound=button(row,"TikTok",v->open(link,""));
  review=button(row,"Revoir",v->open(prefs.getString("take",""),"video/mp4"));
  LinearLayout bottom=new LinearLayout(this);panel.addView(bottom);
  action=button(bottom,"Filmer",v->{
   if(recording!=null){stop();return;}
   if(busy){reset("Annulé");return;}
   if(camera==null){connect();return;}
   if(speech!=null){if(speech.closed)lookup();else prepare();return;}
   if(photo!=null){if(photo.closed)lookup();else prepare();return;}
   if(silent()){prepare();return;}
   if(track==null){
    if(!VideoLibrary.galleryAllowed(this) && !link.isEmpty())videos.launch(VideoLibrary.permissions());
    else lookup();
    return;
   }
   prepare();
  });
  action.setBackgroundColor(0xffffdc98);action.setTextColor(0xff103c34);action.setTextSize(21);
  root.addView(panel,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
  panel.setOnApplyWindowInsetsListener((v,i)->{
   v.setPadding(20,18,20,18+i.getInsets(WindowInsets.Type.systemBars()).bottom);return i;
  });
  setContentView(root);
  getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
  getWindow().getInsetsController().hide(WindowInsets.Type.statusBars());
  reset("Ouverture de la caméra…");
  if(checkSelfPermission(permission)==PERMISSION_GRANTED)connect();
  else requestPermissions(new String[]{permission},1);
 }
 public void onRequestPermissionsResult(int code,String[] p,int[] result){
  super.onRequestPermissionsResult(code,p,result);
  if(code!=1)return;
  if(checkSelfPermission(permission)==PERMISSION_GRANTED)connect();
  else reset("Autorisez la caméra dans les paramètres");
 }
 void open(String url,String type){
  try{
   Intent i=new Intent(Intent.ACTION_VIEW,Uri.parse(url));
   if(!type.isEmpty())i.setDataAndType(Uri.parse(url),type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
   startActivity(i);
  }catch(Exception ex){status.setText(R.string.cannot_open);}
 }
 void connect(){
  if(checkSelfPermission(permission)!=PERMISSION_GRANTED){requestPermissions(new String[]{permission},1);return;}
  action.setEnabled(false);
  var future=ProcessCameraProvider.getInstance(this);
  future.addListener(()->{
   if(isDestroyed())return;
   try{
    var provider=future.get();
    Preview preview=new Preview.Builder().build();
    preview.setSurfaceProvider(view.getSurfaceProvider());
    Recorder recorder=new Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.HIGHEST)).build();
    var capture=VideoCapture.withOutput(recorder);
    provider.bindToLifecycle(this,CameraSelector.DEFAULT_FRONT_CAMERA,preview,capture);
    camera=capture;
    lookup();
   }catch(Exception e){reset("Caméra indisponible · réessayer");}
  },getMainExecutor());
 }
 boolean silent(){
  return speech==null && photo==null && track==null && !link.isEmpty() && !getIntent().hasExtra(Intent.EXTRA_STREAM) && !searching;
 }
 void reset(String message){
  if(timer!=null)timer.cancel();timer=null;
  if(player!=null)player.release();
  player=null; recording=null; busy=false;
  count.setText("");status.setText(message);
  gallery.setEnabled(!searching);choose.setEnabled(!searching);
  sound.setEnabled(!link.isEmpty());review.setEnabled(prefs.contains("take"));
  choose.setVisibility(speech==null&&photo==null?View.VISIBLE:View.GONE);
  gallery.setVisibility(speech==null&&photo==null&&track==null&&!link.isEmpty()?View.VISIBLE:View.GONE);
  sound.setVisibility(link.isEmpty()?View.GONE:View.VISIBLE);
  action.setEnabled(!searching);
  action.setText(camera==null?"Activer la caméra":searching?"Recherche…":(speech!=null&&speech.closed)||(photo!=null&&photo.closed)?"Réessayer":silent()?"Filmer sans son · 3 s":track!=null||speech!=null||photo!=null?"Filmer  ·  3 s":
   !link.isEmpty()&&!VideoLibrary.galleryAllowed(this)?"Autoriser les vidéos":"Actualiser");
 }
 void prepare(){
  busy=true;gallery.setEnabled(false);choose.setEnabled(false);review.setEnabled(false);sound.setEnabled(false);
  action.setText(R.string.cancel_take);status.setText(R.string.preparing_audio);
  try{
   if(speech!=null||photo!=null||silent()){countdown();return;}
   player=new MediaPlayer();
   player.setDataSource(this,Uri.parse(track));
   player.setOnErrorListener((mp,a,b)->{
    if(recording!=null)stop();else reset("Audio illisible · vérifiez le dossier");
    return true;
   });
   player.setOnCompletionListener(mp->{
    if(mp!=player)return;
    playbackEnded=true;
    android.util.Log.i("Studio","Playback complete; waiting for video target "+targetUs);
    action.postDelayed(()->{if(player==mp && recording!=null)stop();},1500);
   });
   player.setOnPreparedListener(mp->{
    if(mp!=player)return;
    countdown();
   });
   player.prepareAsync();
  }catch(Exception e){reset("Audio inaccessible · vérifiez le dossier");}
 }
 void countdown(){
    status.setText(R.string.get_ready);
    timer=new CountDownTimer(3000,100){
     public void onTick(long ms){count.setText(getString(R.string.countdown,(ms+999)/1000));}
     public void onFinish(){count.setText("");record();}
    }.start();
 }
 void record(){
  try{
   ContentValues values=new ContentValues();
   String name="Essence-"+System.currentTimeMillis(); values.put(MediaStore.Video.Media.DISPLAY_NAME,name+"-Original.mp4");
   values.put(MediaStore.Video.Media.RELATIVE_PATH,"Movies/Earth Essence");
   values.put(MediaStore.Video.Media.MIME_TYPE,"video/mp4");
   var output=new MediaStoreOutputOptions.Builder(getContentResolver(),MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
     .setContentValues(values).build();
   offsetUs=-1; playbackEnded=false; targetUs=0; startupUs=0;
   action.setText(R.string.stop_recording);
   recording=camera.getOutput().prepareRecording(this,output).start(getMainExecutor(),event->{
    if(event instanceof VideoRecordEvent.Start && silent())status.setText("Enregistrement sans son");
    if(event instanceof VideoRecordEvent.Status && (player!=null||speech!=null||photo!=null) && action.isEnabled()){
     long recordedUs=event.getRecordingStats().getRecordedDurationNanos()/1000;
     if(offsetUs<0 && recordedUs>0){
      // Start only after the encoder has produced frames. Preserve the lead-in in both files.
      try{
       offsetUs=recordedUs;
       if(speech!=null){speech.start();status.setText("Démarrage TikTok…");return;}
       if(photo!=null){photo.start();status.setText("Démarrage TikTok…");return;}
       targetUs=offsetUs+player.getDuration()*1000L;
       long startNs=System.nanoTime();
       player.start();
       measureStart(player,startNs);
       android.util.Log.i("Studio","Audio offset us="+offsetUs+" target us="+targetUs);
       status.setText(R.string.recording);
      }catch(Exception ex){stop();}
     }
     if(playbackEnded && recordedUs>=targetUs)stop();
    }
    if(event instanceof VideoRecordEvent.Finalize){
     var end=(VideoRecordEvent.Finalize)event;
     if(player!=null){player.release();player=null;}
     if(end.hasError()){if(isDestroyed())discardAudio();reset("Échec vidéo · vérifiez l’espace disponible");return;}
     String uri=end.getOutputResults().getOutputUri().toString();
     prefs.edit().putString("take",uri).putString("last",link).putString(uri,link).apply();
          recording=null;
     if(speech!=null){speech.pause();reset(speech.playing&&!speech.closed?"Original sans son · Galerie / Earth Essence":"Lecture interrompue · original seul");return;}
     if(photo!=null){photo.pause();reset(photo.playing&&!photo.closed?"Original sans son · Galerie / Earth Essence":"Lecture interrompue · original seul");return;}
     if(silent()){reset("Original sans son · Galerie / Earth Essence");return;}
     if(offsetUs<0){if(isDestroyed())discardAudio();reset("Arrêt avant le son · original seul");return;}
     final long leadIn=offsetUs;
     final LinkAudio link=linkAudio;
     final long neededUs=Math.max(1_000_000L,end.getRecordingStats().getRecordedDurationNanos()/1000-leadIn);
     exporting=true;
     action.setEnabled(false);
     status.setText(R.string.exporting);
     Uri reference=link==null?Uri.parse(track):null;
     new Thread(()->{
      String message;
      try{
       Uri source=reference;
       if(link!=null){
        java.io.File aac=link.ensureAac(neededUs);
        source=Uri.fromFile(aac);
       }
       Uri result=Export.save(getApplicationContext(),Uri.parse(uri),source,name,leadIn);
       prefs.edit().putString("take",result.toString()).apply();
       message="2 vidéos · Galerie / Earth Essence";
      }catch(Exception e){
       android.util.Log.e("Studio","Export",e);
       message="Original seul · vérifiez le son AAC et l’espace libre";
      }
      String label=message;
      runOnUiThread(()->{exporting=false;if(!isDestroyed())reset(label);else discardAudio();});
     }).start();
    }
   });
  }catch(Exception e){reset("Impossible de démarrer la vidéo");}
 }
 // Include the observed delay between the start request and the player's media clock.
 // Fall back to the encoder timestamp if Android cannot give a stable measurement.
 void measureStart(MediaPlayer active,long startNs){
  action.postDelayed(new Runnable(){
   final long[] observations=new long[5];
   int n;
   public void run(){
    if(active!=player || recording==null || playbackEnded || !action.isEnabled())return;
    if(System.nanoTime()-startNs>2_000_000_000L)return;
    try{
     var stamp=active.getTimestamp();
     if(stamp!=null && stamp.getMediaClockRate()==1f && stamp.getAnchorMediaTimeUs()>180000){
      long delay=(stamp.getAnchorSystemNanoTime()-startNs)/1000-stamp.getAnchorMediaTimeUs();
      if(delay>=0 && delay<=750000)observations[n++]=delay;
     }
     if(n<observations.length){action.postDelayed(this,85);return;}
     java.util.Arrays.sort(observations);
     if(observations[3]-observations[1]<30000){
      startupUs=observations[2];
      offsetUs+=startupUs;
      targetUs+=startupUs;
      android.util.Log.i("Studio","Player startup us="+startupUs+" adjusted offset us="+offsetUs);
     }
    }catch(IllegalStateException ignored){}
   }
  },250);
 }
 void stop(){
  if(recording==null||!action.isEnabled())return;
  action.setEnabled(false);status.setText(R.string.saving);
  if(player!=null)player.release();
  if(speech!=null)speech.pause();
  if(photo!=null)photo.pause();
  player=null;recording.stop();
 }
 @Override protected void onDestroy(){
  revision++;
  if(lookupThread!=null)lookupThread.interrupt();
  if(!exporting&&recording==null)discardAudio();
  if(speech!=null)speech.close();
  if(photo!=null)photo.close();
  super.onDestroy();
 }
 protected void onPause(){
  if(recording!=null)stop();else if(busy&&!exporting)reset("Prise annulée");
  super.onPause();
 }
}



