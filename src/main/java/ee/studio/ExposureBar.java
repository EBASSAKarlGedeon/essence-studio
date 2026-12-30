package ee.studio;

import android.content.res.ColorStateList;
import android.view.Gravity;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import androidx.camera.core.ExposureState;
import java.text.DecimalFormat;

/** Camera exposure, measured in lens-specific EV increments. Never changes screen brightness. */
final class ExposureBar extends LinearLayout {
 private final CameraSetup camera;
 private final SeekBar slider;
 private final Button reset;
 private final DecimalFormat format=new DecimalFormat("+0.##;-0.##");
 private final CameraUi ui;
 private int lower;
 private float step;

 ExposureBar(Studio host,CameraUi ui,CameraSetup camera){
  super(host);
  this.camera=camera;
  this.ui=ui;
  setGravity(Gravity.CENTER_VERTICAL);
  ImageView sun=new ImageView(host);
  sun.setImageResource(R.drawable.ic_sun);
  sun.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
  addView(sun,new LayoutParams(ui.dp(26),ui.dp(24)));
  slider=new SeekBar(host);
  slider.setContentDescription("Luminosité de la caméra");
  slider.setProgressTintList(ColorStateList.valueOf(CameraUi.MINT));
  slider.setThumbTintList(ColorStateList.valueOf(CameraUi.MINT));
  slider.setProgressBackgroundTintList(ColorStateList.valueOf(0xff7b8e89));
  addView(slider,new LayoutParams(0,ui.dp(48),1));
  reset=ui.button("0 EV",v->{
   slider.setProgress(-lower);
   adjust(0);
   ui.keepExposureVisible();
  });
  reset.setContentDescription("Réinitialiser la luminosité");
  reset.setTextSize(14);
  reset.setTextColor(CameraUi.MINT);
  reset.setMinWidth(ui.dp(80));
  addView(reset,new LayoutParams(-2,-2));
  slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
   @Override public void onStartTrackingTouch(SeekBar bar){ui.holdExposure();}
   @Override public void onStopTrackingTouch(SeekBar bar){ui.keepExposureVisible();}
   @Override public void onProgressChanged(SeekBar bar,int progress,boolean user){
    if(user)adjust(progress+lower);
   }
  });
 }

 void refresh(){
  ExposureState state=camera.exposure();
  boolean supported=state!=null && state.isExposureCompensationSupported();
  slider.setEnabled(supported);
  reset.setEnabled(supported);
  if(!supported){
   reset.setText(R.string.exposure_unavailable);
   return;
  }
  lower=state.getExposureCompensationRange().getLower();
  step=state.getExposureCompensationStep().floatValue();
  slider.setMax(state.getExposureCompensationRange().getUpper()-lower);
  int value=state.getExposureCompensationIndex();
  slider.setProgress(value-lower);
  display(value);
 }

 private void adjust(int index){
  display(index);
  camera.expose(index);
 }

 private void display(int index){
  String value=(index==0?"0":format.format(index*step))+" EV";
  reset.setText(value);
  slider.setStateDescription(value);
 }
}
