package com.ricardo.collage;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.widget.CheckBox;
import java.io.*;

public final class ExifGps {
    private ExifGps() {}
    private static final String PREFS = "reencuadre_estado";
    public static final int REQUEST = 18;
    public static boolean wantsGps(Context c) {
        return c.getSharedPreferences(PREFS,0).getBoolean("copyGps",true);
    }
    public static boolean hasPermission(Context c) {
        return Build.VERSION.SDK_INT < 29 || c.checkSelfPermission(android.Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }
    private static void set(Activity a, boolean enabled) {
        a.getSharedPreferences(PREFS,0).edit().putBoolean("copyGps",enabled).apply();
    }
    public static void askOnce(Activity a) {
        if(wantsGps(a) && !hasPermission(a) && !a.getSharedPreferences(PREFS,0).getBoolean("gpsAsked",false)) {
            a.getSharedPreferences(PREFS,0).edit().putBoolean("gpsAsked",true).apply();
            request(a);
        }
    }
    private static void request(Activity a) {
        a.requestPermissions(new String[]{android.Manifest.permission.ACCESS_MEDIA_LOCATION},REQUEST);
    }
    public static CheckBox createToggle(final Activity a) {
        final CheckBox box = new CheckBox(a);
        box.setText("Copiar GPS");
        box.setTextColor(android.graphics.Color.WHITE);
        box.setChecked(wantsGps(a));
        box.setOnClickListener(v -> {
            boolean on = box.isChecked();
            if(on && !hasPermission(a)) { box.setChecked(false); request(a); }
            else set(a,on);
        });
        return box;
    }
    public static void permissionResult(Activity a,int code,int[] results,CheckBox box) {
        if(code != REQUEST) return;
        boolean on = results != null && results.length > 0 && hasPermission(a);
        set(a,on);
        if(box != null) box.setChecked(on);
    }
    private static ExifInterface readExif(Context c, Uri uri) {
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            return in == null ? null : new ExifInterface(in);
        } catch (Exception unavailable) {
            return null;
        }
    }

    private static void copyTags(ExifInterface from, ExifInterface to, String... tags) {
        if (from == null) return;
        for (String tag : tags) {
            String value = from.getAttribute(tag);
            if (value != null) to.setAttribute(tag, value);
        }
    }

    private static void copyCaptureMetadata(Context c, Uri singleSource, ExifInterface dest) {
        if (singleSource == null) return; // A composite has no single capture date or location.
        ExifInterface src = readExif(c,singleSource);
        copyTags(src, dest, "DateTime", "DateTimeOriginal", "DateTimeDigitized",
                "SubSecTime", "SubSecTimeOriginal", "SubSecTimeDigitized",
                "OffsetTime", "OffsetTimeOriginal", "OffsetTimeDigitized");
        if (!(hasPermission(c) && wantsGps(c))) return;
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            try {
                Uri media = android.provider.MediaStore.getMediaUri(c, singleSource);
                if (media != null) {
                    ExifInterface original = readExif(c,android.provider.MediaStore.setRequireOriginal(media));
                    if (original != null) src = original;
                }
            } catch (RuntimeException unavailable) {
                // Some document providers expose only the SAF stream.
            }
        }
        if (src != null && src.getLatLong(new float[2])) {
            copyTags(src, dest, "GPSLatitude", "GPSLatitudeRef", "GPSLongitude", "GPSLongitudeRef",
                    "GPSAltitude", "GPSAltitudeRef", "GPSDateStamp", "GPSMapDatum");
        }
    }

    public static void save(Context c, Bitmap bitmap, Uri out, Uri singleSource) throws Exception {
        File temp = File.createTempFile("collage-enc-", ".jpg", c.getCacheDir());
        try {
            try (FileOutputStream fos = new FileOutputStream(temp)) {
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 95, fos)) {
                    throw new IllegalStateException("No pude comprimir JPEG");
                }
            }
            ExifInterface exif = new ExifInterface(temp.getAbsolutePath());
            copyCaptureMetadata(c,singleSource, exif);
            exif.setAttribute("ImageWidth", String.valueOf(bitmap.getWidth()));
            exif.setAttribute("ImageLength", String.valueOf(bitmap.getHeight()));
            exif.setAttribute("PixelXDimension", String.valueOf(bitmap.getWidth()));
            exif.setAttribute("PixelYDimension", String.valueOf(bitmap.getHeight()));
            exif.setAttribute(ExifInterface.TAG_ORIENTATION, String.valueOf(ExifInterface.ORIENTATION_NORMAL));
            exif.setAttribute(ExifInterface.TAG_X_RESOLUTION, "300/1");
            exif.setAttribute(ExifInterface.TAG_Y_RESOLUTION, "300/1");
            exif.setAttribute(ExifInterface.TAG_RESOLUTION_UNIT, "2");
            exif.setAttribute(ExifInterface.TAG_COLOR_SPACE, "1");
            exif.saveAttributes();
            try (InputStream in = new java.io.FileInputStream(temp);
                 OutputStream os = c.getContentResolver().openOutputStream(out, "wt")) {
                if (os == null) throw new IllegalStateException("No pude escribir JPEG");
                byte[] buffer = new byte[1024 * 64];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    os.write(buffer, 0, read);
                }
            }
        } finally {
            temp.delete();
        }
    }

}
