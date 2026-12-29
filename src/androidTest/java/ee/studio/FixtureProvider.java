package ee.studio;

import android.content.*;
import android.content.res.AssetFileDescriptor;
import android.database.*;
import android.net.Uri;
import android.os.*;
import java.io.*;

/** A test-only, immutable virtual folder containing just the bundled eight beeps. */
public final class FixtureProvider extends ContentProvider {
    private void guard() {
        if(!"ee.studio".equals(getCallingPackage()) ||
          getContext().getPackageManager().checkSignatures(Binder.getCallingUid(), android.os.Process.myUid())!=0)
            throw new SecurityException("Test client only");
    }
    @Override public boolean onCreate(){return true;}
    @Override public Cursor query(Uri uri,String[] projection,String filter,String[] values,String order) {
        guard();
        MatrixCursor rows=new MatrixCursor(new String[]{"document_id","_display_name"});
        if("/tree/tones/document/tones/children".equals(uri.getPath()))
            rows.addRow(new String[]{"beeps","ZStMb8jn6.m4a"});
        return rows;
    }
    @Override public AssetFileDescriptor openAssetFile(Uri uri, String mode) throws FileNotFoundException {
        guard();
        if(!"r".equals(mode) || !"/tree/tones/document/beeps".equals(uri.getPath()))
            throw new FileNotFoundException("No such test asset");
        return getContext().getResources().openRawResourceFd(ee.studio.test.R.raw.fixture);
    }
    @Override public String getType(Uri uri){return "audio/mp4";}
    @Override public Uri insert(Uri uri,ContentValues cv){throw new UnsupportedOperationException();}
    @Override public int update(Uri uri,ContentValues cv,String sql,String[] args){throw new UnsupportedOperationException();}
    @Override public int delete(Uri uri,String sql,String[] args){throw new UnsupportedOperationException();}
}
