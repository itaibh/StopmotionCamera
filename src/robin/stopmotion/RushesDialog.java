package robin.stopmotion;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.util.Size;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.Collections;
import java.util.List;


public class RushesDialog extends Dialog {

    private int playbackSpeed;
    PlaybackThread playbackThread;
    Size pictureSize;

    public File getAlbumStorageDir() {
        return albumStorageDir;
    }

    public void setAlbumStorageDir(File albumStorageDir) {
        this.albumStorageDir = albumStorageDir;
    }

    File albumStorageDir;

    public Size getPictureSize() {
        return pictureSize;
    }

    public void setPictureSize(Size pictureSize) {
        this.pictureSize = pictureSize;
    }


    public OnionSkinView getOnionSkinView() {
        return onionSkinView;
    }

    public void setOnionSkinView(OnionSkinView onionSkinView) {
        this.onionSkinView = onionSkinView;
    }

    OnionSkinView onionSkinView;

    public File getCurrentDirectory() {
        return currentDirectory;
    }

    public void setCurrentDirectory(File currentDirectory) {
        this.currentDirectory = currentDirectory;
    }

    File currentDirectory;

    public int getPlaybackSpeed() {
        return playbackSpeed;
    }

    public void setPlayBackSpeed(int p) {
        playbackSpeed = p;
    }

    public RushesDialog(Context context) {
        super(context);
    }

    public RushesDialog(Context context, int themeResId) {
        super(context, themeResId);
    }

    protected RushesDialog(Context context, boolean cancelable, OnCancelListener cancelListener) {
        super(context, cancelable, cancelListener);
    }


    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        setContentView(R.layout.stopmotion_rushes_panel);
    }

    private void updateSelectionButtons(SquashedPreview squashedPreview, Button btnSelectFrame, Button btnShareFrames) {
        if (btnSelectFrame != null) {
            btnSelectFrame.setText(squashedPreview.isCurrentSelected() ? "✓ Sel" : getContext().getString(R.string.label_select_frame));
        }
        if (btnShareFrames != null) {
            int count = squashedPreview.getSelectedCount();
            btnShareFrames.setText(count > 0 ? ("Share (" + count + ")") : getContext().getString(R.string.label_share_frames));
        }
    }

    private void stopPlaybackIfRunning(ImageButton buttonPlay) {
        if (playbackThread != null) {
            playbackThread.setRunning(false);
            playbackThread = null;
        }
        if (buttonPlay != null) {
            buttonPlay.setTooltipText(StopmotionCamera.PLAY);
            buttonPlay.setImageDrawable(getContext().getDrawable(android.R.drawable.ic_media_play));
        }
    }

    protected void onStart() {
        super.onStart();

        final TextView fpsText = (TextView) findViewById(R.id.fps);
        fpsText.setText(String.valueOf(playbackSpeed));

        final SquashedPreview squashedPreview = (SquashedPreview) findViewById(R.id.view);
        final Button btnSelectFrame = (Button) findViewById(R.id.btnSelectFrame);
        final Button btnShareFrames = (Button) findViewById(R.id.btnShareFrames);
        final Button btnRushesSession = (Button) findViewById(R.id.btnRushesSession);
        final Button btnCloseRushes = (Button) findViewById(R.id.btnCloseRushes);
        final ImageButton buttonPlay = (ImageButton) findViewById(R.id.play);

        final SeekBar playbackSpeedBar = (SeekBar) findViewById(R.id.playbackSpeed);
        playbackSpeedBar.setMax(StopmotionCamera.MAX_FPS);
        playbackSpeedBar.setMin(1);
        playbackSpeedBar.setProgress(Math.max(1, playbackSpeed));

        playbackSpeedBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                playbackSpeed = Math.max(1, progress);
                fpsText.setText(String.valueOf(playbackSpeed));
                if (playbackThread != null)
                    playbackThread.setPlayBackSpeed(playbackSpeed);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });

        final SeekBar previewSeekBar = (SeekBar) findViewById(R.id.previewSeekBar);
        squashedPreview.setSeekbar(previewSeekBar);
        squashedPreview.setDirectory(currentDirectory.getPath(), StopmotionCamera.THUMBNAIL_SUBFOLDER);
        updateSelectionButtons(squashedPreview, btnSelectFrame, btnShareFrames);

        previewSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                squashedPreview.setImageNumber(progress);
                updateSelectionButtons(squashedPreview, btnSelectFrame, btnShareFrames);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });

        squashedPreview.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (squashedPreview.getNumberImages() > 0) {
                    squashedPreview.toggleSelected(squashedPreview.getImageNumber());
                    updateSelectionButtons(squashedPreview, btnSelectFrame, btnShareFrames);
                }
            }
        });

        btnSelectFrame.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (squashedPreview.getNumberImages() == 0) return;
                squashedPreview.toggleSelected(squashedPreview.getImageNumber());
                updateSelectionButtons(squashedPreview, btnSelectFrame, btnShareFrames);
            }
        });

        btnShareFrames.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (squashedPreview.getNumberImages() == 0) {
                    Toast.makeText(getContext(), "No frames to share", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (squashedPreview.getSelectedCount() > 0) {
                    ShareFileProvider.shareImageFiles(getContext(), squashedPreview.getSelectedMainFiles());
                    return;
                }
                final int curNum = squashedPreview.getImageNumber() + 1;
                final int total = squashedPreview.getNumberImages();
                String[] options = new String[]{
                        "Share current frame (#" + curNum + ")",
                        "Select frames from grid...",
                        "Share all frames (" + total + ")"
                };
                new AlertDialog.Builder(getContext())
                        .setTitle("Share Frames")
                        .setItems(options, new OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                if (which == 0) {
                                    File f = squashedPreview.getCurrentMainFile();
                                    if (f != null && f.exists()) {
                                        ShareFileProvider.shareImageFiles(getContext(), Collections.singletonList(f));
                                    } else {
                                        Toast.makeText(getContext(), "Frame file not found", Toast.LENGTH_SHORT).show();
                                    }
                                } else if (which == 1) {
                                    new FrameExportDialog(getContext(), currentDirectory).show();
                                } else if (which == 2) {
                                    ShareFileProvider.shareImageFiles(getContext(), squashedPreview.getAllDisplayedMainFiles());
                                }
                            }
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            }
        });

        btnRushesSession.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final List<SessionFramesHelper.SessionInfo> sessions = SessionFramesHelper.listSessionsWithFrames(getContext());
                boolean foundOriginals = false;
                for (SessionFramesHelper.SessionInfo s : sessions) {
                    if (s.isOriginal) {
                        foundOriginals = true;
                        break;
                    }
                }
                final boolean hasOriginals = foundOriginals;

                int extraCount = hasOriginals ? 1 : 0;
                String[] labels = new String[sessions.size() + extraCount];
                for (int i = 0; i < sessions.size(); i++) {
                    SessionFramesHelper.SessionInfo s = sessions.get(i);
                    labels[i] = s.name + " (" + s.frameCount + " frame" + (s.frameCount == 1 ? "" : "s") + ")"
                            + (s.isOriginal ? " [original storage]" : "")
                            + (s.dir.equals(currentDirectory) ? " [active]" : "");
                }
                if (hasOriginals) {
                    labels[sessions.size()] = "🗑 Delete All Original Storage Images";
                }

                new AlertDialog.Builder(getContext())
                        .setTitle("Select / Manage Sessions")
                        .setItems(labels, new OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, final int which) {
                                if (hasOriginals && which == sessions.size()) {
                                    new AlertDialog.Builder(getContext())
                                            .setTitle("Delete Original Storage Images")
                                            .setMessage("Delete all frames and sessions stored in the original (app-private) storage folder?")
                                            .setPositiveButton("Delete All Original", new OnClickListener() {
                                                @Override
                                                public void onClick(DialogInterface d, int w) {
                                                    int deleted = SessionFramesHelper.deleteAllOriginalFolderImages(getContext());
                                                    Toast.makeText(getContext(), "Deleted " + deleted + " frame(s) from original storage", Toast.LENGTH_SHORT).show();
                                                    stopPlaybackIfRunning(buttonPlay);
                                                    squashedPreview.setDirectory();
                                                    previewSeekBar.setProgress(0);
                                                    updateSelectionButtons(squashedPreview, btnSelectFrame, btnShareFrames);
                                                }
                                            })
                                            .setNegativeButton("Cancel", null)
                                            .show();
                                    return;
                                }

                                final SessionFramesHelper.SessionInfo targetSession = sessions.get(which);
                                String[] options = new String[]{
                                        "Switch to this session",
                                        "Delete session folder"
                                };
                                new AlertDialog.Builder(getContext())
                                        .setTitle(targetSession.name + (targetSession.isOriginal ? " [original storage]" : ""))
                                        .setItems(options, new OnClickListener() {
                                            @Override
                                            public void onClick(DialogInterface d, int optionWhich) {
                                                if (optionWhich == 0) {
                                                    stopPlaybackIfRunning(buttonPlay);
                                                    currentDirectory = targetSession.dir;
                                                    albumStorageDir = currentDirectory;
                                                    squashedPreview.setDirectory(currentDirectory.getPath(), StopmotionCamera.THUMBNAIL_SUBFOLDER);
                                                    previewSeekBar.setProgress(0);
                                                    updateSelectionButtons(squashedPreview, btnSelectFrame, btnShareFrames);
                                                } else if (optionWhich == 1) {
                                                    new AlertDialog.Builder(getContext())
                                                            .setTitle("Delete Session")
                                                            .setMessage("Delete session " + targetSession.name + " and all its frames?")
                                                            .setPositiveButton("Delete", new OnClickListener() {
                                                                @Override
                                                                public void onClick(DialogInterface d2, int w2) {
                                                                    boolean ok = SessionFramesHelper.deleteSession(targetSession.dir);
                                                                    Toast.makeText(getContext(), ok ? "Deleted session " + targetSession.name : "Failed to delete session", Toast.LENGTH_SHORT).show();
                                                                    stopPlaybackIfRunning(buttonPlay);
                                                                    List<SessionFramesHelper.SessionInfo> remaining = SessionFramesHelper.listSessionsWithFrames(getContext());
                                                                    if (!remaining.isEmpty()) {
                                                                        currentDirectory = remaining.get(0).dir;
                                                                        albumStorageDir = currentDirectory;
                                                                        squashedPreview.setDirectory(currentDirectory.getPath(), StopmotionCamera.THUMBNAIL_SUBFOLDER);
                                                                    } else {
                                                                        squashedPreview.setDirectory();
                                                                    }
                                                                    previewSeekBar.setProgress(0);
                                                                    updateSelectionButtons(squashedPreview, btnSelectFrame, btnShareFrames);
                                                                }
                                                            })
                                                            .setNegativeButton("Cancel", null)
                                                            .show();
                                                }
                                            }
                                        })
                                        .setNegativeButton("Cancel", null)
                                        .show();
                            }
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            }
        });

        btnCloseRushes.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
            }
        });

        Button btnFrameLeft = (Button) findViewById(R.id.frameLeft);
        btnFrameLeft.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                int total = squashedPreview.getNumberImages();
                if (total == 0) return;
                int current = squashedPreview.getImageNumber();
                if (current == 0) {
                    current = total;
                }
                current--;
                squashedPreview.setImageNumber(current);
                updateSelectionButtons(squashedPreview, btnSelectFrame, btnShareFrames);
            }
        });

        Button btnFrameRight = (Button) findViewById(R.id.frameRight);
        btnFrameRight.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                int total = squashedPreview.getNumberImages();
                if (total == 0) return;
                int current = squashedPreview.getImageNumber();
                current++;
                if (current >= total) {
                    current = 0;
                }
                squashedPreview.setImageNumber(current);
                updateSelectionButtons(squashedPreview, btnSelectFrame, btnShareFrames);
            }
        });

        Button buttonSetSkins = (Button) findViewById(R.id.setSkins);
        buttonSetSkins.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (squashedPreview.previewImages == null || squashedPreview.previewImages.length == 0 || onionSkinView == null) {
                    Toast.makeText(getContext(), "No frames available", Toast.LENGTH_SHORT).show();
                    return;
                }
                int maxSkins = Math.max(1, onionSkinView.getNumSkins());
                int loadedCount = 0;

                if (squashedPreview.getSelectedCount() == 0) {
                    File curFile = squashedPreview.getCurrentMainFile();
                    if (curFile != null && curFile.exists()) {
                        Bitmap baseBmp = SessionFramesHelper.decodeThumbOrMain(currentDirectory, curFile, 1280);
                        if (baseBmp != null) {
                            onionSkinView.skinsClear();
                            onionSkinView.setBmp(baseBmp);
                            onionSkinView.updateBackground();
                            Toast.makeText(getContext(), "Set Frame #" + (squashedPreview.getImageNumber() + 1) + " as base image for new shot", Toast.LENGTH_SHORT).show();
                            dismiss();
                            return;
                        }
                    }
                }

                onionSkinView.skinsClear();
                if (squashedPreview.getSelectedCount() > 0) {
                    List<Integer> selected = squashedPreview.getSelectedIndices();
                    int start = Math.max(0, selected.size() - maxSkins);
                    for (int i = start; i < selected.size(); i++) {
                        int idx = selected.get(i);
                        if (idx >= 0 && idx < squashedPreview.previewImages.length && squashedPreview.previewImages[idx] != null) {
                            onionSkinView.setBmp(squashedPreview.previewImages[idx]);
                            loadedCount++;
                        }
                    }
                } else {
                    int end = Math.max(0, Math.min(squashedPreview.previewImages.length - 1, previewSeekBar.getProgress()));
                    int start = Math.max(0, end - maxSkins + 1);
                    for (int nn = start; nn <= end; nn++) {
                        if (squashedPreview.previewImages[nn] != null) {
                            onionSkinView.setBmp(squashedPreview.previewImages[nn]);
                            loadedCount++;
                        }
                    }
                }
                onionSkinView.updateBackground();
                Toast.makeText(getContext(),
                        "Loaded " + loadedCount + " onion skin" + (loadedCount == 1 ? "" : "s"),
                        Toast.LENGTH_SHORT).show();
            }
        });

        buttonPlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                CharSequence tooltip = buttonPlay.getTooltipText();
                boolean isPlay = tooltip == null || StopmotionCamera.PLAY.equals(tooltip.toString());
                if (isPlay) {
                    if (squashedPreview.previewImages == null || squashedPreview.previewImages.length == 0) return;

                    buttonPlay.setImageDrawable(getContext().getDrawable(android.R.drawable.ic_media_pause));
                    buttonPlay.setTooltipText(StopmotionCamera.STOP);
                    playbackThread = new PlaybackThread(previewSeekBar, playbackSpeed);
                    playbackThread.setRunning(true);
                    playbackThread.start();
                } else {
                    stopPlaybackIfRunning(buttonPlay);
                }
            }
        });

        final Button buttonEncode = (Button) findViewById(R.id.encode);

        buttonEncode.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (getPictureSize() == null) {
                    Toast.makeText(getContext(), "no picture size set! (perhaps no pictures?)", Toast.LENGTH_SHORT).show();
                } else {
                    String inputSpec = buildFfmpegInputSpec();
                    ClipboardManager clipboard = (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
                    ClipData clip = ClipData.newPlainText("ffmpeg string for termux", "ffmpeg -r " + Math.max(1, playbackSpeed) + " -f image2 -s "
                            + getPictureSize().getWidth() + "x" + getPictureSize().getHeight() + " "
                            + inputSpec + " -vcodec libx264 -crf 25 -pix_fmt yuv420p "
                            + getAlbumStorageDir() + "/out.mp4");
                    clipboard.setPrimaryClip(clip);
                    Toast.makeText(getContext(), "ffmpeg command copied", Toast.LENGTH_SHORT).show();
                }
            }
        });

        Button btnDeleteCurrent = findViewById(R.id.deleteCurrent);
        btnDeleteCurrent.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                int im = squashedPreview.getImageNumber();
                Toast.makeText(getContext(), "delete " + squashedPreview.deleteImage(im, true), Toast.LENGTH_SHORT).show();
                squashedPreview.setDirectory();
                squashedPreview.setImageNumber(im);
                previewSeekBar.setProgress(squashedPreview.getImageNumber());
                updateSelectionButtons(squashedPreview, btnSelectFrame, btnShareFrames);
            }
        });

        Button btnDeleteAll = findViewById(R.id.deleteAll);
        btnDeleteAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                int im = squashedPreview.getImageNumber();
                if (squashedPreview.deleteAll()) {
                    Toast.makeText(getContext(), "deleted all", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(getContext(), "Error", Toast.LENGTH_SHORT).show();
                }
                squashedPreview.setDirectory();
                squashedPreview.setImageNumber(im);
                previewSeekBar.setProgress(0);
                updateSelectionButtons(squashedPreview, btnSelectFrame, btnShareFrames);
            }
        });
    }

    private String buildFfmpegInputSpec() {
        File dir = getCurrentDirectory() != null ? getCurrentDirectory() : getAlbumStorageDir();
        String basePath = (getAlbumStorageDir() != null ? getAlbumStorageDir() : dir).getAbsolutePath();
        File[] frames = SessionFramesHelper.listMainFrames(dir);
        if (frames.length == 0) {
            return "-i " + basePath + "/" + StopmotionCamera.IMAGE_NUMBER_FORMAT + ".jpg";
        }
        String commonPrefix = null;
        boolean allSamePrefixed = true;
        boolean allLegacyDigits = true;
        for (File f : frames) {
            String name = f.getName();
            String base = name.endsWith(".jpg") ? name.substring(0, name.length() - 4) : name;
            int idx = base.lastIndexOf('_');
            if (idx >= 0 && idx + 1 < base.length() && base.substring(idx + 1).matches("\\d+")) {
                allLegacyDigits = false;
                String p = base.substring(0, idx + 1);
                if (commonPrefix == null) {
                    commonPrefix = p;
                } else if (!commonPrefix.equals(p)) {
                    allSamePrefixed = false;
                    break;
                }
            } else {
                allSamePrefixed = false;
                if (!base.matches("\\d{7}")) {
                    allLegacyDigits = false;
                }
            }
        }
        if (allSamePrefixed && commonPrefix != null) {
            return "-i " + basePath + "/" + commonPrefix + StopmotionCamera.ORDINAL_NUMBER_FORMAT + ".jpg";
        }
        if (allLegacyDigits) {
            return "-i " + basePath + "/" + StopmotionCamera.IMAGE_NUMBER_FORMAT + ".jpg";
        }
        return "-pattern_type glob -i '" + basePath + "/*.jpg'";
    }

    @Override
    protected void onStop() {
        if (playbackThread != null) {
            playbackThread.setRunning(false);
            playbackThread = null;
        }
        super.onStop();
    }

}
