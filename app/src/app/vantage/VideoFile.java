package app.vantage;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** A new video in DCIM/Vantage, hidden until keep(). */
final class VideoFile {
    private final ContentResolver files;
    private final Uri uri;
    final ParcelFileDescriptor out;

    VideoFile(Context c, String suffix) throws Exception {
        files = c.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, "VANTAGE_" + new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date()) + suffix + ".mp4");
        v.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4");
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, "DCIM/Vantage");
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        uri = files.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new java.io.IOException("the phone would not create the file");
        out = files.openFileDescriptor(uri, "rw");
    }

    void keep() throws Exception {
        out.close();
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.IS_PENDING, 0);
        files.update(uri, v, null, null);
    }

    void discard() {
        try {
            out.close();
        } catch (java.io.IOException ignored) {
        }
        files.delete(uri, null, null);
    }
}
