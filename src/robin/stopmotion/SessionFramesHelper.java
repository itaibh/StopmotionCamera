package robin.stopmotion;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.os.Environment;
import android.util.Log;
import android.widget.Toast;

import java.io.File;
import java.io.FilenameFilter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public final class SessionFramesHelper {

    private static final String LOGTAG = "StopmotionCameraLog-SessionHelper";

    public static class SessionInfo {
        public final File dir;
        public final String name;
        public final int frameCount;
        public final long lastModified;

        public SessionInfo(File dir, String name, int frameCount, long lastModified) {
            this.dir = dir;
            this.name = name;
            this.frameCount = frameCount;
            this.lastModified = lastModified;
        }
    }

    private SessionFramesHelper() {
    }

    public static File getPicturesBaseDir(Context context) {
        File picturesBase = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES);
        if (picturesBase == null) {
            picturesBase = new File(context.getFilesDir(), "Pictures");
        }
        return picturesBase;
    }

    public static List<SessionInfo> listSessionsWithFrames(Context context) {
        List<SessionInfo> sessions = new ArrayList<>();
        File base = getPicturesBaseDir(context);
        File[] children = base.listFiles();
        if (children == null) return sessions;

        for (File dir : children) {
            if (!dir.isDirectory()) continue;
            File[] jpgs = listMainFrames(dir);
            if (jpgs.length > 0) {
                long latest = dir.lastModified();
                for (File f : jpgs) {
                    if (f.lastModified() > latest) {
                        latest = f.lastModified();
                    }
                }
                sessions.add(new SessionInfo(dir, dir.getName(), jpgs.length, latest));
            }
        }

        Collections.sort(sessions, new Comparator<SessionInfo>() {
            @Override
            public int compare(SessionInfo a, SessionInfo b) {
                int timeCmp = Long.compare(b.lastModified, a.lastModified);
                if (timeCmp != 0) return timeCmp;
                return b.name.compareTo(a.name);
            }
        });
        return sessions;
    }

    public static File[] listMainFrames(File sessionDir) {
        if (sessionDir == null || !sessionDir.isDirectory()) return new File[0];
        File[] files = sessionDir.listFiles(new FilenameFilter() {
            @Override
            public boolean accept(File dir, String name) {
                return name.endsWith(".jpg");
            }
        });
        if (files == null) return new File[0];
        Arrays.sort(files, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return a.getName().compareTo(b.getName());
            }
        });
        return files;
    }

    public static File getThumbFileForMain(File sessionDir, File mainJpg) {
        if (sessionDir == null || mainJpg == null) return null;
        String name = mainJpg.getName();
        String base = name.endsWith(".jpg") ? name.substring(0, name.length() - 4) : name;
        File thumbDir = new File(sessionDir.getPath() + StopmotionCamera.THUMBNAIL_SUBFOLDER);
        File thumb = new File(thumbDir, base + ".thumb.jpg");
        return thumb.exists() ? thumb : null;
    }

    public static Bitmap decodeThumbOrMain(File sessionDir, File mainJpg, int maxDim) {
        File thumb = getThumbFileForMain(sessionDir, mainJpg);
        if (thumb != null) {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(thumb.getAbsolutePath(), opts);
            opts.inSampleSize = computeInSampleSize(opts.outWidth, opts.outHeight, maxDim);
            opts.inJustDecodeBounds = false;
            Bitmap bmp = BitmapFactory.decodeFile(thumb.getAbsolutePath(), opts);
            if (bmp != null) {
                return bmp;
            }
        }
        if (mainJpg != null && mainJpg.exists()) {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(mainJpg.getAbsolutePath(), opts);
            opts.inSampleSize = computeInSampleSize(opts.outWidth, opts.outHeight, maxDim);
            opts.inJustDecodeBounds = false;
            Bitmap raw = BitmapFactory.decodeFile(mainJpg.getAbsolutePath(), opts);
            if (raw != null) {
                return applyExifOrientation(raw, mainJpg);
            }
        }
        return null;
    }

    private static int computeInSampleSize(int width, int height, int maxDim) {
        int inSampleSize = 1;
        if (maxDim <= 0) return 1;
        while ((width / inSampleSize) > maxDim * 2 || (height / inSampleSize) > maxDim * 2) {
            inSampleSize *= 2;
        }
        return inSampleSize;
    }

    public static Bitmap applyExifOrientation(Bitmap bitmap, File file) {
        try {
            ExifInterface exif = new ExifInterface(file.getAbsolutePath());
            int orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            int degrees = 0;
            if (orientation == ExifInterface.ORIENTATION_ROTATE_90) {
                degrees = 90;
            } else if (orientation == ExifInterface.ORIENTATION_ROTATE_180) {
                degrees = 180;
            } else if (orientation == ExifInterface.ORIENTATION_ROTATE_270) {
                degrees = 270;
            }
            if (degrees != 0) {
                Matrix matrix = new Matrix();
                matrix.postRotate(degrees);
                Bitmap rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
                if (rotated != bitmap) {
                    bitmap.recycle();
                }
                return rotated;
            }
        } catch (Exception ex) {
            Log.w(LOGTAG, "Could not inspect EXIF orientation", ex);
        }
        return bitmap;
    }

    public static void loadLastFramesIntoOnionSkin(final Activity activity, final File sessionDir, final OnionSkinView onionSkinView) {
        if (activity == null || sessionDir == null || onionSkinView == null) return;
        final int count = Math.max(1, onionSkinView.getNumSkins());

        new Thread(new Runnable() {
            @Override
            public void run() {
                File[] frames = listMainFrames(sessionDir);
                final List<Bitmap> loaded = new ArrayList<>();
                if (frames.length > 0) {
                    int start = Math.max(0, frames.length - count);
                    for (int i = start; i < frames.length; i++) {
                        Bitmap bmp = decodeThumbOrMain(sessionDir, frames[i], 1280);
                        if (bmp != null) {
                            loaded.add(bmp);
                        }
                    }
                }

                activity.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (activity.isFinishing() || activity.isDestroyed()) {
                            for (Bitmap b : loaded) b.recycle();
                            return;
                        }
                        if (loaded.isEmpty()) {
                            Toast.makeText(activity, "No frames found in " + sessionDir.getName(), Toast.LENGTH_SHORT).show();
                            return;
                        }
                        onionSkinView.skinsClear();
                        for (Bitmap b : loaded) {
                            onionSkinView.setBmp(b);
                        }
                        onionSkinView.updateBackground();
                        Toast.makeText(activity,
                                "Loaded " + loaded.size() + " onion skin" + (loaded.size() == 1 ? "" : "s") + " from " + sessionDir.getName(),
                                Toast.LENGTH_SHORT).show();
                    }
                });
            }
        }).start();
    }
}
