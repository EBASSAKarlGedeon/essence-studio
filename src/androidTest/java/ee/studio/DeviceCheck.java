package ee.studio;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import androidx.camera.core.*;
import androidx.camera.lifecycle.ProcessCameraProvider;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/** Runs only when explicitly started via adb am instrument on the paired test device. */
public final class DeviceCheck extends Instrumentation {
    private Studio studio;
    private boolean share;
    private String post,approved;
    private boolean real,live,talk,silent;
    private static final String FIXTURE_PREFS = "device-test-only";
    @Override public void callActivityOnCreate(Activity a, Bundle state){
        super.callActivityOnCreate(a,state);
        if((share || real || talk || silent) && a instanceof Studio s){
            // Use a separate preference file for this activity. Never replace the real folder.
            String library=s.prefs.getString("library",null);
            s.prefs=a.getSharedPreferences(FIXTURE_PREFS,Context.MODE_PRIVATE);
            s.prefs.edit().clear().putString("library",share?"content://ee.studio.test.fixture/tree/tones":library).apply();
        }
    }
    private Pattern pattern;
    private ProcessCameraProvider provider;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        share=args!=null && "true".equals(args.getString("share"));
        post=args==null?null:args.getString("post");
        approved=args==null?null:args.getString("approved");
        live=args!=null && "true".equals(args.getString("live"));
        talk=post!=null && SpeechPlayer.accepts(post);
        real=(post!=null || live) && approved!=null;
        silent=post!=null&&!real&&!talk;
        start();
    }
    private void ui(Runnable r) {
        AtomicReference<Throwable> problem = new AtomicReference<>();
        runOnMainSync(() -> { try { r.run(); } catch(Throwable t){problem.set(t);} });
        if(problem.get()!=null)throw new IllegalStateException(problem.get());
    }
    private void until(String name, int timeout, BooleanSupplier ready) {
        long deadline=SystemClock.elapsedRealtime()+timeout;
        while(SystemClock.elapsedRealtime()<deadline){
            if(pattern!=null && pattern.failure!=null)throw new IllegalStateException(pattern.failure);
            boolean[] ok={false};
            ui(()->ok[0]=ready.getAsBoolean());
            if(ok[0])return;
            SystemClock.sleep(100);
        }
        throw new IllegalStateException("Timeout: "+name+" "+studio.status.getText());
    }
    @Override public void onStart() {
        Bundle result=new Bundle();
        boolean passed=false;
        try {
            Context c=getTargetContext();
            Intent i=new Intent(Intent.ACTION_MAIN).setClassName(c,"ee.studio.Studio")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK);
            if(share)i.setAction(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT,"https://vt.tiktok.com/ZStMb8jn6/");
            if(live){
                if(!real)throw new IllegalArgumentException("Local test source required");
                ActivityMonitor monitor=addMonitor("ee.studio.Studio",null,false);
                android.util.Log.i("StudioTest","Waiting for share");
                studio=(Studio)waitForMonitorWithTimeout(monitor,135000);
                if(studio==null)throw new IllegalStateException("No incoming share");
                if(!Intent.ACTION_SEND.equals(studio.getIntent().getAction()) || studio.link.isEmpty())
                    throw new IllegalStateException("Expected an Android video link share");
                result.putBoolean("live_share",true);
                result.putString("share_type",studio.getIntent().getType());
                result.putBoolean("attachment",studio.getIntent().hasExtra(Intent.EXTRA_STREAM));
            }else{
                if(real||talk||silent)i.setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,post);
                studio=(Studio)startActivitySync(i);
            }
            until("front camera",25000,()->studio.camera!=null && studio.hasWindowFocus() && !studio.searching);
            final boolean link=post!=null && !real;
            final boolean[] mode=new boolean[3]; // speech, linkAudio, silent
            ui(()->{
                mode[0]=link && studio.speech!=null && studio.speech.ready;
                mode[1]=link && studio.linkAudio!=null && studio.track!=null;
                mode[2]=link && !mode[0] && !mode[1] && studio.silent();
            });
            if(!mode[2] && studio.track==null && !mode[0])throw new IllegalStateException("No audio: "+studio.status.getText());
            if(link){
                result.putBoolean("link_speech",mode[0]);
                result.putBoolean("link_audio",mode[1]);
                result.putBoolean("link_silent",mode[2]);
                result.putString("link_status",studio.status.getText().toString());
            }
            pattern=new Pattern();
            provider=ProcessCameraProvider.getInstance(c).get(5,TimeUnit.SECONDS);
            ui(()->{
                provider.unbindAll();
                Preview preview=new Preview.Builder().build();
                preview.setSurfaceProvider(studio.view.getSurfaceProvider());
                UseCaseGroup masked=new UseCaseGroup.Builder()
                    .addUseCase(studio.camera).addUseCase(preview).addEffect(pattern.effect()).build();
                provider.bindToLifecycle(studio,CameraSelector.DEFAULT_FRONT_CAMERA,masked);
            });
            until("synthetic video frames",10000,()->pattern.frames.get()>=6);
            ui(()->{
                if(!studio.hasWindowFocus() || !studio.action.isEnabled())throw new IllegalStateException("Focus lost");
                if(mode[2] && (!studio.silent() || !studio.link.equals(post)))throw new IllegalStateException("Unexpected source "+studio.status.getText());
                if(mode[0]||mode[2]){
                    if(studio.audio!=null||studio.track!=null||studio.linkAudio!=null||studio.getIntent().hasExtra(Intent.EXTRA_STREAM)||studio.view.getWidth()!=studio.view.getRootView().getWidth())throw new IllegalStateException("Link or preview");
                } else if(real){
                    if(studio.audio==null || !"metadata".equals(studio.audio.kind) ||
                       !approved.equals(studio.audio.source.toString()) || studio.audio.durationUs>60_000_000)
                        throw new IllegalStateException("No match to approved local clip");
                    result.putString("source",studio.audio.kind);
                    result.putBoolean("verified_local_source",true);
                    result.putBoolean("end_card_trimmed",studio.audio.cardRemoved);
                    result.putLong("expected_us",studio.audio.durationUs);
                } else if(mode[1]){
                    if(studio.audio!=null || studio.getIntent().hasExtra(Intent.EXTRA_STREAM) || studio.linkAudio.durationUs<=0)
                        throw new IllegalStateException("Unexpected link source "+studio.status.getText());
                    result.putLong("expected_us",studio.linkAudio.durationUs);
                } else if(!studio.track.startsWith(share?"content://ee.studio.test.fixture/":"android.resource:"))
                    throw new IllegalStateException("Expected test mode");
                studio.action.performClick();
            });
            until("countdown",3000,()->studio.timer!=null);
            if(mode[0]||mode[2]){
                if(mode[2]){until("record",10000,()->studio.recording!=null); SystemClock.sleep(3500);}
                else until("embed clock",16000,()->studio.speech.playing && studio.recording!=null && studio.speech.position>=3500);
                ui(()->{
                    if(mode[0])result.putLong("speech_ms",studio.speech.position);
                    result.putString("preview",studio.view.getWidth()+"x"+studio.view.getHeight());
                    result.putLong("offset_us",studio.offsetUs);
                    studio.stop();
                });
                until("save",10000,()->!studio.busy);
                result.putString("status",studio.status.getText().toString());
                passed=result.getString("status").startsWith("Original sans son");
                return;
            }
            until("audible playback clock",12000,()->studio.player!=null && studio.recording!=null &&
                studio.offsetUs>=0 && studio.player.isPlaying() && studio.player.getCurrentPosition()>=750);
            ui(()->result.putInt("player_position_ms",studio.player.getCurrentPosition()));
            until("export",mode[1]?420000:(real?75000:26000),()->!studio.busy && studio.recording==null && !studio.exporting);
            ui(()->{
                result.putString("status",studio.status.getText().toString());
                result.putBoolean("share_fixture",share);
                result.putLong("offset_us",studio.offsetUs);
                result.putLong("player_startup_us",studio.startupUs);
                result.putLong("target_us",studio.targetUs);
                result.putBoolean("audio_complete",studio.playbackEnded);
            });
            if(real){
                if(!result.getString("status").startsWith("2 vidéos"))throw new IllegalStateException("No export");
                VerifyOnPhone.check(c,studio.audio.source,studio.audio.playback,
                    Uri.parse(studio.prefs.getString("take","")),studio.offsetUs,result);
                if(Math.abs(result.getLong("expected_us")-result.getLong("monitor_duration_us"))>50000)
                    throw new IllegalStateException("Audio duration");
                long tail=result.getLong("video_duration_us")-result.getLong("monitor_duration_us")-studio.offsetUs;
                result.putLong("tail_us",tail);
                if(Math.abs(tail)>40000)throw new IllegalStateException("Unexpected video tail");
            }
            if(mode[1]){
                if(!result.getString("status").startsWith("2 vidéos"))throw new IllegalStateException("No export");
                java.io.File aac=studio.linkAudio.aacFile();
                if(aac==null || !aac.isFile())throw new IllegalStateException("Link AAC missing");
                Uri sound=Uri.fromFile(aac);
                VerifyOnPhone.check(c,sound,sound,Uri.parse(studio.prefs.getString("take","")),studio.offsetUs,result);
                long audioUs=result.getLong("audio_duration_us");
                result.putLong("link_aac_duration_us",audioUs);
                if(audioUs<studio.offsetUs+2_000_000L)throw new IllegalStateException("Link audio too short "+audioUs);
                long tail=result.getLong("video_duration_us")-result.getLong("audio_duration_us");
                result.putLong("tail_us",tail);
                if(tail<-1000 || tail>400_000)throw new IllegalStateException("Unexpected video tail "+tail);
            }
            passed=result.getString("status").startsWith("2 vidéos") && (mode[1]||result.getBoolean("audio_complete"));
        } catch (Throwable error) {
            result.putString("error",android.util.Log.getStackTraceString(error));
        } finally {
            if(pattern!=null)result.putInt("pattern_frames",pattern.frames.get());
            ui(()->{
                if(studio!=null){studio.stop();if(studio.hasWindowFocus())studio.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME));studio.finish();}
                if(provider!=null)provider.unbindAll();
            });
            if(pattern!=null)pattern.close();
            if(share||real||talk)getTargetContext().deleteSharedPreferences(FIXTURE_PREFS);
            finish(passed?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
        }
    }
}
