package robin.stopmotion;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class FrameExportDialog extends Dialog {

    private final File preferredSessionDir;
    private List<SessionFramesHelper.SessionInfo> sessions = new ArrayList<>();
    private File activeSessionDir;
    private File[] mainFiles = new File[0];
    private final Set<Integer> selectedPositions = new TreeSet<>();
    private final LruCache<String, Bitmap> thumbCache = new LruCache<>(120);
    private final ExecutorService loaderExecutor = Executors.newFixedThreadPool(2);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private GridView gridView;
    private Button shareButton;
    private TextView emptyText;
    private FrameGridAdapter adapter;

    public FrameExportDialog(Context context, File preferredSessionDir) {
        super(context);
        this.preferredSessionDir = preferredSessionDir;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);

        sessions = SessionFramesHelper.listSessionsWithFrames(getContext());

        float density = getContext().getResources().getDisplayMetrics().density;
        int pad = (int) (10 * density);

        LinearLayout root = new LinearLayout(getContext());
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundColor(Color.parseColor("#1E1E1E"));

        TextView title = new TextView(getContext());
        title.setText("Export / Share Frames");
        title.setTextColor(Color.WHITE);
        title.setTextSize(18f);
        title.setPadding(0, 0, 0, (int) (6 * density));
        root.addView(title);

        Spinner sessionSpinner = new Spinner(getContext());
        List<String> sessionLabels = new ArrayList<>();
        int initialIndex = 0;
        for (int i = 0; i < sessions.size(); i++) {
            SessionFramesHelper.SessionInfo s = sessions.get(i);
            sessionLabels.add(s.name + " (" + s.frameCount + ")" + (s.isOriginal ? " [original storage]" : ""));
            if (preferredSessionDir != null && s.dir.equals(preferredSessionDir)) {
                initialIndex = i;
            }
        }
        if (sessionLabels.isEmpty()) {
            sessionLabels.add("No sessions with frames");
        }
        ArrayAdapter<String> spinnerAdapter = new ArrayAdapter<>(getContext(), android.R.layout.simple_spinner_item, sessionLabels);
        spinnerAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sessionSpinner.setAdapter(spinnerAdapter);
        if (!sessions.isEmpty()) {
            sessionSpinner.setSelection(initialIndex);
        }
        root.addView(sessionSpinner, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        emptyText = new TextView(getContext());
        emptyText.setText("No captured frames found.");
        emptyText.setTextColor(Color.LTGRAY);
        emptyText.setGravity(Gravity.CENTER);
        emptyText.setPadding(0, (int) (24 * density), 0, (int) (24 * density));
        emptyText.setVisibility(View.GONE);
        root.addView(emptyText);

        gridView = new GridView(getContext());
        int screenWidthDp = (int) (getContext().getResources().getDisplayMetrics().widthPixels / density);
        gridView.setNumColumns(screenWidthDp >= 520 ? 5 : 3);
        gridView.setHorizontalSpacing((int) (6 * density));
        gridView.setVerticalSpacing((int) (6 * density));
        gridView.setPadding(0, (int) (8 * density), 0, (int) (8 * density));
        adapter = new FrameGridAdapter();
        gridView.setAdapter(adapter);
        gridView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (selectedPositions.contains(position)) {
                    selectedPositions.remove(position);
                } else {
                    selectedPositions.add(position);
                }
                updateShareButtonLabel();
                adapter.notifyDataSetChanged();
            }
        });
        LinearLayout.LayoutParams gridParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(gridView, gridParams);

        LinearLayout bottomBar = new LinearLayout(getContext());
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setGravity(Gravity.CENTER_VERTICAL);

        Button btnAll = new Button(getContext());
        btnAll.setText("All");
        btnAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectedPositions.clear();
                for (int i = 0; i < mainFiles.length; i++) {
                    selectedPositions.add(i);
                }
                updateShareButtonLabel();
                adapter.notifyDataSetChanged();
            }
        });

        Button btnNone = new Button(getContext());
        btnNone.setText("None");
        btnNone.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectedPositions.clear();
                updateShareButtonLabel();
                adapter.notifyDataSetChanged();
            }
        });

        Button btnCancel = new Button(getContext());
        btnCancel.setText("Close");
        btnCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
            }
        });

        shareButton = new Button(getContext());
        shareButton.setText("Share (0)");
        shareButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (selectedPositions.isEmpty()) {
                    Toast.makeText(getContext(), "Tap frames to select them first", Toast.LENGTH_SHORT).show();
                    return;
                }
                List<File> toShare = new ArrayList<>();
                for (Integer idx : selectedPositions) {
                    if (idx >= 0 && idx < mainFiles.length) {
                        toShare.add(mainFiles[idx]);
                    }
                }
                ShareFileProvider.shareImageFiles(getContext(), toShare);
            }
        });

        final Button btnDelete = new Button(getContext());
        btnDelete.setText("Delete (0)");
        btnDelete.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (selectedPositions.isEmpty()) {
                    Toast.makeText(getContext(), "Tap frames to select them first", Toast.LENGTH_SHORT).show();
                    return;
                }
                final int count = selectedPositions.size();
                new android.app.AlertDialog.Builder(getContext())
                        .setTitle("Delete Frames")
                        .setMessage("Delete " + count + " selected frame" + (count == 1 ? "" : "s") + "?")
                        .setPositiveButton("Delete", new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(android.content.DialogInterface dialog, int which) {
                                int deleted = 0;
                                for (Integer idx : selectedPositions) {
                                    if (idx >= 0 && idx < mainFiles.length) {
                                        File mainFile = mainFiles[idx];
                                        File thumb = SessionFramesHelper.getThumbFileForMain(activeSessionDir, mainFile);
                                        if (mainFile.exists() && mainFile.delete()) {
                                            deleted++;
                                        }
                                        if (thumb != null && thumb.exists()) {
                                            thumb.delete();
                                        }
                                    }
                                }
                                Toast.makeText(getContext(), "Deleted " + deleted + " frame" + (deleted == 1 ? "" : "s"), Toast.LENGTH_SHORT).show();
                                if (activeSessionDir != null) {
                                    loadSession(activeSessionDir);
                                }
                            }
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            }
        });

        LinearLayout.LayoutParams btnWeight = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        bottomBar.addView(btnAll, btnWeight);
        bottomBar.addView(btnNone, btnWeight);
        bottomBar.addView(btnCancel, btnWeight);
        bottomBar.addView(shareButton, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f));
        bottomBar.addView(btnDelete, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f));
        root.addView(bottomBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        if (getWindow() != null) {
            int w = (int) (getContext().getResources().getDisplayMetrics().widthPixels * 0.94f);
            int h = (int) (getContext().getResources().getDisplayMetrics().heightPixels * 0.90f);
            getWindow().setLayout(w, h);
        }

        sessionSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < sessions.size()) {
                    loadSession(sessions.get(position).dir);
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        if (!sessions.isEmpty()) {
            loadSession(sessions.get(initialIndex).dir);
        } else {
            emptyText.setVisibility(View.VISIBLE);
            gridView.setVisibility(View.GONE);
        }
    }

    private void loadSession(File dir) {
        activeSessionDir = dir;
        mainFiles = SessionFramesHelper.listMainFrames(dir);
        selectedPositions.clear();
        updateShareButtonLabel();
        if (mainFiles.length == 0) {
            emptyText.setVisibility(View.VISIBLE);
            gridView.setVisibility(View.GONE);
        } else {
            emptyText.setVisibility(View.GONE);
            gridView.setVisibility(View.VISIBLE);
        }
        adapter.notifyDataSetChanged();
    }

    private void updateShareButtonLabel() {
        if (shareButton != null) {
            shareButton.setText("Share (" + selectedPositions.size() + ")");
        }
    }

    @Override
    protected void onStop() {
        loaderExecutor.shutdownNow();
        thumbCache.evictAll();
        super.onStop();
    }

    private class FrameGridAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return mainFiles.length;
        }

        @Override
        public Object getItem(int position) {
            return mainFiles[position];
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(final int position, View convertView, ViewGroup parent) {
            float density = getContext().getResources().getDisplayMetrics().density;
            int cellHeight = (int) (100 * density);

            FrameLayout cell;
            ImageView imageView;
            TextView badge;
            if (convertView instanceof FrameLayout) {
                cell = (FrameLayout) convertView;
                imageView = (ImageView) cell.getChildAt(0);
                badge = (TextView) cell.getChildAt(1);
            } else {
                cell = new FrameLayout(getContext());
                cell.setLayoutParams(new GridView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, cellHeight));
                int borderPad = (int) (3 * density);
                cell.setPadding(borderPad, borderPad, borderPad, borderPad);

                imageView = new ImageView(getContext());
                imageView.setScaleType(ImageView.ScaleType.CENTER_CROP);
                imageView.setBackgroundColor(Color.DKGRAY);
                cell.addView(imageView, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                badge = new TextView(getContext());
                badge.setTextSize(12f);
                badge.setPadding((int) (6 * density), (int) (2 * density), (int) (6 * density), (int) (2 * density));
                FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
                cell.addView(badge, badgeParams);
            }

            boolean isSelected = selectedPositions.contains(position);
            cell.setBackgroundColor(isSelected ? Color.parseColor("#4CAF50") : Color.TRANSPARENT);
            badge.setText(isSelected ? ("✓ #" + (position + 1)) : ("#" + (position + 1)));
            badge.setTextColor(Color.WHITE);
            badge.setBackgroundColor(isSelected ? Color.parseColor("#CC2E7D32") : Color.parseColor("#99000000"));

            final File file = mainFiles[position];
            final String key = file.getAbsolutePath();
            imageView.setTag(key);

            Bitmap cached = thumbCache.get(key);
            if (cached != null && !cached.isRecycled()) {
                imageView.setImageBitmap(cached);
            } else {
                imageView.setImageBitmap(null);
                final File sessionDir = activeSessionDir;
                final ImageView targetView = imageView;
                loaderExecutor.execute(new Runnable() {
                    @Override
                    public void run() {
                        final Bitmap bmp = SessionFramesHelper.decodeThumbOrMain(sessionDir, file, 220);
                        if (bmp != null) {
                            thumbCache.put(key, bmp);
                            mainHandler.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (key.equals(targetView.getTag())) {
                                        targetView.setImageBitmap(bmp);
                                    }
                                }
                            });
                        }
                    }
                });
            }

            return cell;
        }
    }
}
