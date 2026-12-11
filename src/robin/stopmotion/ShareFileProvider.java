package robin.stopmotion;

import android.content.ClipData;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.widget.Toast;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class ShareFileProvider extends ContentProvider {

    public static final String AUTHORITY = "robin.stopmotion.fileprovider";

    @Override
    public boolean onCreate() {
        return true;
    }

    private static List<File> getAllowedRoots(Context context) {
        List<File> roots = new ArrayList<>();
        roots.add(SessionFramesHelper.getPicturesBaseDir(context));
        roots.addAll(SessionFramesHelper.getOriginalPicturesBaseDirs(context));
        roots.add(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES));
        roots.add(Environment.getExternalStorageDirectory());
        return roots;
    }

    public static Uri getUriForFile(Context context, File file) throws IOException {
        String fileCanonical = file.getCanonicalPath();
        File matchedRoot = null;
        for (File root : getAllowedRoots(context)) {
            if (root == null || !root.exists()) continue;
            String rootCanonical = root.getCanonicalPath();
            if (fileCanonical.startsWith(rootCanonical + File.separator) || fileCanonical.equals(rootCanonical)) {
                matchedRoot = root;
                break;
            }
        }
        if (matchedRoot == null) {
            throw new SecurityException("File is outside shareable directory: " + fileCanonical);
        }
        String rootCanonical = matchedRoot.getCanonicalPath();
        String relPath = fileCanonical.substring(rootCanonical.length());
        if (relPath.startsWith(File.separator)) {
            relPath = relPath.substring(1);
        }
        Uri.Builder builder = new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY);
        for (String segment : relPath.split(java.util.regex.Pattern.quote(File.separator))) {
            if (!segment.isEmpty()) {
                builder.appendPath(segment);
            }
        }
        return builder.build();
    }

    public static void shareImageFiles(Context context, List<File> files) {
        if (files == null || files.isEmpty()) {
            Toast.makeText(context, "No frames selected", Toast.LENGTH_SHORT).show();
            return;
        }
        ArrayList<Uri> uris = new ArrayList<>();
        for (File f : files) {
            if (f != null && f.exists()) {
                try {
                    uris.add(getUriForFile(context, f));
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
        }
        if (uris.isEmpty()) {
            Toast.makeText(context, "No valid frame files found", Toast.LENGTH_SHORT).show();
            return;
        }

        Intent intent;
        if (uris.size() == 1) {
            intent = new Intent(Intent.ACTION_SEND);
            intent.setType("image/jpeg");
            intent.putExtra(Intent.EXTRA_STREAM, uris.get(0));
            intent.setClipData(ClipData.newUri(context.getContentResolver(), "Stopmotion Frame", uris.get(0)));
        } else {
            intent = new Intent(Intent.ACTION_SEND_MULTIPLE);
            intent.setType("image/jpeg");
            intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
            ClipData clipData = ClipData.newUri(context.getContentResolver(), "Stopmotion Frames", uris.get(0));
            for (int i = 1; i < uris.size(); i++) {
                clipData.addItem(new ClipData.Item(uris.get(i)));
            }
            intent.setClipData(clipData);
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Intent chooser = Intent.createChooser(intent, "Share " + uris.size() + " frame" + (uris.size() == 1 ? "" : "s"));
        if (!(context instanceof android.app.Activity)) {
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        context.startActivity(chooser);
    }

    private File resolveFile(Uri uri) throws FileNotFoundException {
        Context ctx = getContext();
        if (ctx == null) throw new FileNotFoundException("No context");
        List<String> segments = uri.getPathSegments();
        if (segments == null || segments.isEmpty()) {
            throw new FileNotFoundException("Empty path");
        }
        for (File root : getAllowedRoots(ctx)) {
            if (root == null || !root.exists()) continue;
            File target = root;
            for (String seg : segments) {
                target = new File(target, seg);
            }
            try {
                String rootCanonical = root.getCanonicalPath();
                String targetCanonical = target.getCanonicalPath();
                if ((targetCanonical.startsWith(rootCanonical + File.separator) || targetCanonical.equals(rootCanonical)) && target.exists()) {
                    return new File(targetCanonical);
                }
            } catch (IOException ignored) {}
        }
        throw new FileNotFoundException("Invalid path: " + uri);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        File file;
        try {
            file = resolveFile(uri);
        } catch (FileNotFoundException e) {
            return null;
        }
        if (projection == null) {
            projection = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        }
        String[] cols = new String[projection.length];
        Object[] values = new Object[projection.length];
        int i = 0;
        for (String col : projection) {
            if (OpenableColumns.DISPLAY_NAME.equals(col)) {
                cols[i] = OpenableColumns.DISPLAY_NAME;
                values[i++] = file.getName();
            } else if (OpenableColumns.SIZE.equals(col)) {
                cols[i] = OpenableColumns.SIZE;
                values[i++] = file.length();
            }
        }
        String[] finalCols = new String[i];
        Object[] finalValues = new Object[i];
        System.arraycopy(cols, 0, finalCols, 0, i);
        System.arraycopy(values, 0, finalValues, 0, i);
        MatrixCursor cursor = new MatrixCursor(finalCols, 1);
        cursor.addRow(finalValues);
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        return "image/jpeg";
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) {
            throw new SecurityException("Read-only provider");
        }
        File file = resolveFile(uri);
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
