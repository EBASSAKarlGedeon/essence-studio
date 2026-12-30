package ee.studio;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.media.ThumbnailUtils;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;
import android.provider.MediaStore.Video.Media;
import android.util.Size;
import android.widget.Button;
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory;
import java.io.IOException;

/** A read-only shortcut to the last accessible take. Never rewrites the recorded URI. */
// Keep the platform button for Studio’s native Material theme.
@android.annotation.SuppressLint("AppCompatCustomView")
final class LastTakeButton extends Button implements SharedPreferences.OnSharedPreferenceChangeListener {
 private final Studio host;
 private final int size;
 private CancellationSignal request;
 private Drawable placeholder;
 private SharedPreferences observed;
 private Uri displayed;
 private boolean allowed;

 LastTakeButton(Studio host,int size){
  super(host);
  this.host=host;
  this.size=size;
  setContentDescription("Revoir la dernière prise");
 }

 void openTake(){
  if(displayed!=null)host.open(displayed.toString(),"video/mp4");
 }

 @Override public void setEnabled(boolean enabled){
  allowed=enabled;
  super.setEnabled(enabled && displayed!=null);
 }

 @Override protected void onAttachedToWindow(){
  super.onAttachedToWindow();
  if(placeholder==null)placeholder=getCompoundDrawables()[1];
  observed=host.prefs;
  observed.registerOnSharedPreferenceChangeListener(this);
  refresh();
 }

 @Override public void onWindowFocusChanged(boolean focused){
  super.onWindowFocusChanged(focused);
  // The user may delete the clip in the external video viewer.
  if(focused && observed!=null && request==null)refresh();
 }

 @Override protected void onDetachedFromWindow(){
  if(observed!=null)observed.unregisterOnSharedPreferenceChangeListener(this);
  observed=null;
  if(request!=null)request.cancel();
  request=null;
  super.onDetachedFromWindow();
 }

 @Override public void onSharedPreferenceChanged(SharedPreferences prefs,String key){
  if("take".equals(key))refresh();
 }

 private Uri latest(ContentResolver resolver,String saved,CancellationSignal token){
  String[] projection={Media._ID};
  if(!saved.isEmpty()){
   Uri take=Uri.parse(saved);
   try(var row=resolver.query(take,projection,null,null,null,token)){
    if(row!=null && row.moveToFirst())return take;
   }catch(SecurityException unavailable){
    // The saved reference may no longer be accessible.
   }
  }
  // Only request one completed video from this app's own output folder.
  Bundle args=new Bundle();
  args.putString(ContentResolver.QUERY_ARG_SQL_SELECTION,
    Media.OWNER_PACKAGE_NAME+"=? AND "+Media.RELATIVE_PATH+"=? AND "+
    Media.DISPLAY_NAME+" LIKE ? AND "+Media.IS_PENDING+"=0 AND "+Media.IS_TRASHED+"=0");
  args.putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
    new String[]{host.getPackageName(),"Movies/Earth Essence/","Essence-%.mp4"});
  args.putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER,Media.DATE_ADDED+" DESC, "+Media._ID+" DESC");
  args.putInt(ContentResolver.QUERY_ARG_LIMIT,1);
  try(var row=resolver.query(Media.EXTERNAL_CONTENT_URI,projection,args,token)){
   if(row!=null && row.moveToFirst())return ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI,row.getLong(0));
  }
  return null;
 }

 private void refresh(){
  if(request!=null)request.cancel();
  CancellationSignal token=new CancellationSignal();
  request=token;
  String saved=observed.getString("take","");
  var resolver=host.getContentResolver();
  new Thread(()->{
   Uri uri=null;
   Bitmap image=null;
   try{
    uri=latest(resolver,saved,token);
    if(uri!=null){
     Bitmap raw=resolver.loadThumbnail(uri,new Size(size*2,size*2),token);
     image=ThumbnailUtils.extractThumbnail(raw,size*2,size*2);
    }
   }catch(OperationCanceledException ignored){
    return;
   }catch(IOException | RuntimeException unavailable){
    // A known video can still be opened even when its thumbnail cannot be decoded.
    android.util.Log.w("LastTake","Thumbnail unavailable: "+unavailable.getClass().getSimpleName());
   }
   Uri result=uri;
   Bitmap bitmap=image;
   post(()->{
    if(token!=request || token.isCanceled())return;
    request=null;
    displayed=result;
    setEnabled(allowed);
    setContentDescription(result==null?"Aucune prise à revoir":"Revoir la dernière prise");
    setCompoundDrawables(null,bitmap==null?placeholder:thumbnail(bitmap),null,null);
   });
  },"Last take thumbnail").start();
 }

 private Drawable thumbnail(Bitmap bitmap){
  var picture=RoundedBitmapDrawableFactory.create(getResources(),bitmap);
  picture.setCircular(true);
  GradientDrawable edge=new GradientDrawable();
  edge.setShape(GradientDrawable.OVAL);
  edge.setStroke(Math.max(1,size/32),0xecffffff);
  LayerDrawable thumb=new LayerDrawable(new Drawable[]{picture,edge});
  thumb.setBounds(0,0,size,size);
  return thumb;
 }
}
