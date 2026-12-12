package robin.stopmotion;

import java.io.*;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.*;
import android.hardware.camera2.*;
import android.hardware.camera2.params.MeteringRectangle;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.hardware.display.DisplayManager;
import android.media.ExifInterface;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.Size;
import android.view.*;
import android.content.Intent;
import android.net.Uri;
import android.widget.*;

public class StopmotionCamera extends Activity implements SurfaceHolder.Callback {

    private static final int THUMB_HEIGHT = 480;
    private static final int REQUEST_CAMERA_PERMISSION = 1001;
    private static final int REQUEST_PICK_IMAGE = 1002;
    private static final String PREFS_NAME = "StopmotionCameraPreferences";

    private static final int ITEMID_PREVIEW = 12;
    private static final int ITEMID_PICTURE = 23;
    private static final int ITEMID_ASPECT = 27;
    private static final int ITEMID_FOCUS = 31;
    private static final int ITEMID_PREVIEW_FRAMES = 35;
    private static final int ITEMID_LENS = 39;

    private static final int GROUPID_PREVIEW = 0;
    private static final int GROUPID_PICTURE = 1;
    private static final int GROUPID_ASPECT = 2;
    private static final int GROUPID_OTHER = 3;
    private static final int GROUPID_FOCUS = 4;
    private static final int GROUPID_PREVIEW_FRAMES = 5;
    private static final int GROUPID_LENS = 6;

    private static final int[] PREVIEW_FRAME_PRESETS = {3, 5, 8, 12, 15, 20, 30, 50, 0};
    public static int MAX_IMAGES = 1000;
    public static final String PLAY = "Play";
    public static final String STOP = "Stop";
    public static final String IMAGE_NUMBER_FORMAT = "%07d";
    public static final String ORDINAL_NUMBER_FORMAT = "%03d";
    public static final String SCENE_NUMBER_FORMAT = "%02d";
    private static final String DEFAULT_IMAGE_PREFIX = "scene";
    public static int MAX_FPS = 30;
    private String dateFormat = "yyyy-MM-dd-HH";
    private final String defaultDateFormat = "yyyy-MM-dd";
    private String imagePrefix = DEFAULT_IMAGE_PREFIX;
    private int sceneNumber = 1;

    public static String LOGTAG = "StopmotionCameraLog-StopmotionCamera";
    public static String BUTTON_TOGGLE_STRETCH = "Toggle";
    public static String THUMBNAIL_SUBFOLDER = "/thumb";

    public static String CHANGE_DATE_FORMAT = "Settings";
    public static String IMAGE_PREFIX_SCENE = "Image Prefix & Scene...";
    public static String SHOW_RUSHES = "Preview";
    public static String SHOW_LAST_PREVIEW = "Video Preview (Last)";
    public static String LOAD_ONION_SKINS = "Load Onion Skins...";
    public static String EXPORT_SHARE_FRAMES = "Export / Share Frames...";

    public static final String FOCUS_AF_LOCK = "af-lock";
    public static final String FOCUS_MANUAL = "manual";
    public static final String FOCUS_CONTINUOUS = "continuous-picture";
    public static final String FOCUS_MACRO = "macro";

    private int numSkins = 3;
    private int playbackSpeed = 10;
    private int previewLastFrames = 12;

    private volatile boolean takingPicture = false;

    Process process;

    private CameraManager cameraManager;
    private CameraDevice cameraDevice;
    private CameraCaptureSession captureSession;
    private CaptureRequest.Builder previewRequestBuilder;
    private ImageReader imageReader;
    private HandlerThread cameraBgThread;
    private Handler cameraBgHandler;
    private final Semaphore cameraOpenCloseLock = new Semaphore(1);
    private volatile boolean cameraOpening = false;

    private List<CameraLensInfo> availableLenses = new ArrayList<>();
    private CameraLensInfo activeLens = null;
    private String selectedLensId = "";

    SurfaceView surfaceView;
    SurfaceHolder surfaceHolder;
    Button testButton;
    Button afButton;
    Button playLastButton;
    Button camButton;
    Button sceneButton;
    LinearLayout onionOpacityBar;
    SeekBar seekOnionOpacity;
    TextView txtBlendLive;
    TextView txtBlendSkin;
    TextView txtBlendPercent;
    LinearLayout manualFocusBar;
    SeekBar seekManualFocus;
    TextView txtManualFocusVal;
    Button btnMfToAf;

    boolean previewing = false;
    private boolean previewingLastFrames = false;
    private boolean loadingLastFrames = false;
    private final List<Bitmap> lastFramesPreviewBitmaps = new ArrayList<>();
    private int lastFramesPreviewIndex = 0;
    private final Handler previewHandler = new Handler(Looper.getMainLooper());
    private Runnable previewTickRunnable = null;

    Bitmap lastPicture = null;
    int alignment;
    File currentDirectory;

    Size previewSize = null;
    Size pictureSize = null;

    OnionSkinView onionSkinView;
    LinearLayout layoutOnionSkin;

    boolean stretch = false;

    private int lastGoodHeight = 0;
    private int lastGoodWidth = 0;
    private String aspectLock = "None";
    private String currentPreviewSize = "";
    private String currentPictureSize = "";
    private String savedPreviewSizeStr = "";
    private String savedPictureSizeStr = "";

    private String focusMode = FOCUS_AF_LOCK;
    private boolean focusBeforeCapture = false;
    private boolean aeLock = false;
    private float manualFocusDistance = 0f;
    private float lastMeasuredFocusDistance = 0f;
    private MeteringRectangle activeFocusRegion = null;
    private float lastTouchX = -1f;
    private float lastTouchY = -1f;
    private float activeReticleX = -1f;
    private float activeReticleY = -1f;
    private volatile boolean afTriggerPending = false;
    private volatile boolean captureAfterAfPending = false;
    private final Runnable afTimeoutRunnable = new Runnable() {
        @Override
        public void run() {
            if (afTriggerPending) {
                afTriggerPending = false;
                if (captureAfterAfPending) {
                    captureAfterAfPending = false;
                    captureStillPictureNow();
                } else {
                    if (onionSkinView != null && activeReticleX >= 0f) {
                        onionSkinView.showFocusReticle(activeReticleX, activeReticleY, OnionSkinView.FOCUS_STATE_LOCKED);
                    }
                    Toast.makeText(StopmotionCamera.this, "Focus locked", Toast.LENGTH_SHORT).show();
                }
            }
        }
    };

    private int displayOrientation = 0;
    private int jpegRotation = 0;
    private boolean surfaceReady = false;
    private boolean permissionRequested = false;
    private DisplayManager.DisplayListener displayListener = null;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        setContentView(R.layout.main_camera_activity);
        getWindow().setFormat(PixelFormat.UNKNOWN);

        cameraManager = (CameraManager) getSystemService(Context.CAMERA_SERVICE);

        surfaceView = findViewById(R.id.surface_view);
        surfaceHolder = surfaceView.getHolder();
        surfaceHolder.addCallback(this);

        layoutOnionSkin = findViewById(R.id.layoutOnionSkin);
        initOnionskin(layoutOnionSkin, 3);

        testButton = findViewById(R.id.testButton);
        testButton.setText("...");
        testButton.setOnClickListener(new Button.OnClickListener() {
            public void onClick(View v) {
                showMainPopupMenu();
            }
        });

        afButton = findViewById(R.id.afButton);
        afButton.setOnClickListener(new Button.OnClickListener() {
            public void onClick(View v) {
                if (previewingLastFrames) {
                    stopLastFramesPreview();
                }
                if (FOCUS_MANUAL.equals(focusMode)) {
                    setFocusModeAndUpdate(FOCUS_AF_LOCK);
                }
                triggerManualFocus(false, 0f, 0f, false);
            }
        });
        afButton.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                showQuickFocusDialog();
                return true;
            }
        });

        playLastButton = findViewById(R.id.playLastButton);
        updatePlayLastButtonLabel();
        playLastButton.setOnClickListener(new Button.OnClickListener() {
            public void onClick(View v) {
                toggleLastFramesPreview();
            }
        });
        playLastButton.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                showPreviewFramesCountDialog();
                return true;
            }
        });

        camButton = findViewById(R.id.camButton);
        camButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showCameraLensPickerDialog();
            }
        });
        camButton.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                cycleRearLens();
                return true;
            }
        });

        sceneButton = findViewById(R.id.sceneButton);
        updateSceneButtonLabel();
        sceneButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                incrementSceneNumber();
            }
        });
        sceneButton.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                showPrefixAndSceneDialog();
                return true;
            }
        });

        onionOpacityBar = findViewById(R.id.onionOpacityBar);
        seekOnionOpacity = findViewById(R.id.seekOnionOpacity);
        txtBlendLive = findViewById(R.id.txtBlendLive);
        txtBlendSkin = findViewById(R.id.txtBlendSkin);
        txtBlendPercent = findViewById(R.id.txtBlendPercent);

        if (seekOnionOpacity != null) {
            seekOnionOpacity.setMax(255);
            seekOnionOpacity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (fromUser) {
                        applyOnionOpacity(progress, false);
                    }
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                    save();
                }
            });
        }
        if (txtBlendLive != null) {
            txtBlendLive.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    applyOnionOpacity(0, true);
                    save();
                }
            });
        }
        if (txtBlendSkin != null) {
            txtBlendSkin.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    applyOnionOpacity(255, true);
                    save();
                }
            });
        }
        if (txtBlendPercent != null) {
            txtBlendPercent.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    applyOnionOpacity(128, true);
                    save();
                }
            });
        }

        manualFocusBar = findViewById(R.id.manualFocusBar);
        seekManualFocus = findViewById(R.id.seekManualFocus);
        txtManualFocusVal = findViewById(R.id.txtManualFocusVal);
        btnMfToAf = findViewById(R.id.btnMfToAf);

        seekManualFocus.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (activeLens == null || !activeLens.supportsManualFocus) return;
                float t = progress / 1000f;
                manualFocusDistance = t * t * activeLens.minimumFocusDistance;
                updateManualFocusReadout();
                if (fromUser && FOCUS_MANUAL.equals(focusMode)) {
                    updateRepeatingPreviewRequest();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                save();
            }
        });

        btnMfToAf.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setFocusModeAndUpdate(FOCUS_AF_LOCK);
                triggerManualFocus(false, 0f, 0f, false);
            }
        });

        if (surfaceView.getParent() instanceof View) {
            ((View) surfaceView.getParent()).addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                           int oldLeft, int oldTop, int oldRight, int oldBottom) {
                    int newW = right - left;
                    int newH = bottom - top;
                    int oldW = oldRight - oldLeft;
                    int oldH = oldBottom - oldTop;
                    if (newW > 0 && newH > 0 && (newW != oldW || newH != oldH) && previewSize != null) {
                        setSize(previewSize.getWidth(), previewSize.getHeight());
                    }
                }
            });
        }

        currentDirectory = getAlbumStorageDir();
        load();
        onionSkinView.restorePersistedSkins();
        Log.d(LOGTAG, "created");
    }

    Button.OnClickListener buttonClickListener = new Button.OnClickListener() {
        @Override
        public void onClick(View arg0) {
            Log.d(LOGTAG, "on click listener");
            if (previewingLastFrames) {
                stopLastFramesPreview();
                return;
            }
            if (takingPicture || cameraDevice == null || captureSession == null || !previewing) return;

            takingPicture = true;
            if (focusBeforeCapture && activeLens != null && activeLens.supportsAutoFocus
                    && !FOCUS_MANUAL.equals(focusMode)) {
                triggerManualFocus(activeFocusRegion != null, lastTouchX, lastTouchY, true);
            } else {
                captureStillPictureNow();
            }
        }
    };

    private void captureStillPictureNow() {
        if (cameraDevice == null || captureSession == null || imageReader == null) {
            takingPicture = false;
            return;
        }
        updateOrientationState();
        try {
            CaptureRequest.Builder captureBuilder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            captureBuilder.addTarget(imageReader.getSurface());
            applyCommonParameters(captureBuilder);
            captureBuilder.set(CaptureRequest.JPEG_ORIENTATION, jpegRotation);

            captureSession.capture(captureBuilder.build(), new CameraCaptureSession.CaptureCallback() {
                @Override
                public void onCaptureFailed(CameraCaptureSession session, CaptureRequest request, CaptureFailure failure) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            takingPicture = false;
                            Toast.makeText(StopmotionCamera.this, "Capture failed", Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            }, cameraBgHandler);

            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    Toast.makeText(StopmotionCamera.this, "ding!", Toast.LENGTH_SHORT).show();
                }
            });
        } catch (Exception ex) {
            Log.e(LOGTAG, "Failed to take picture!", ex);
            takingPicture = false;
            Toast.makeText(StopmotionCamera.this, "Failed to take picture", Toast.LENGTH_SHORT).show();
        }
    }

    private void handleCapturedJpegBytes(final byte[] jpegBytes) {
        if (jpegBytes == null || jpegBytes.length == 0) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    takingPicture = false;
                }
            });
            return;
        }

        final File targetDir = resolveAlbumStorageDirNoUi();
        Bitmap rawDecoded = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.length);
        if (rawDecoded == null) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    takingPicture = false;
                }
            });
            return;
        }
        final Bitmap decoded = applyExifOrientation(rawDecoded, jpegBytes);

        String stamp = buildNextFrameBaseName(targetDir);
        final File targetFile = new File(targetDir, stamp + ".jpg");
        File thumbDir = new File(targetDir.getPath() + THUMBNAIL_SUBFOLDER);
        if (!thumbDir.exists()) {
            thumbDir.mkdirs();
        }
        File thumbFile = new File(thumbDir, stamp + ".thumb.jpg");

        int thumbWidth = Math.max(1, THUMB_HEIGHT * decoded.getWidth() / Math.max(1, decoded.getHeight()));
        Bitmap smallerPicture = Bitmap.createScaledBitmap(decoded, thumbWidth, THUMB_HEIGHT, false);
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        smallerPicture.compress(Bitmap.CompressFormat.JPEG, 30, stream);
        byte[] byteArray = stream.toByteArray();
        if (smallerPicture != decoded) {
            smallerPicture.recycle();
        }

        try (OutputStream imageFileOS = new FileOutputStream(targetFile)) {
            imageFileOS.write(jpegBytes);
            imageFileOS.flush();
        } catch (IOException e) {
            Log.e(LOGTAG, "Failed writing picture", e);
        }

        try (OutputStream thumbFileOS = new FileOutputStream(thumbFile)) {
            thumbFileOS.write(byteArray);
            thumbFileOS.flush();
        } catch (IOException e) {
            Log.e(LOGTAG, "Failed writing thumbnail", e);
        }

        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    currentDirectory = targetDir;
                    lastPicture = decoded;
                    onionSkinView.setBmp(decoded);
                    onionSkinView.updateBackground();
                    Log.d(LOGTAG, "picture " + targetFile.getAbsolutePath());
                } finally {
                    takingPicture = false;
                }
            }
        });
    }

    private Bitmap applyExifOrientation(Bitmap bitmap, byte[] jpegBytes) {
        try {
            ExifInterface exif = new ExifInterface(new ByteArrayInputStream(jpegBytes));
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

    @Override
    public void onRestoreInstanceState(Bundle bundle) {
        super.onRestoreInstanceState(bundle);
        stretch = bundle.getBoolean("stretch", false);
        onionSkinView.setOpacity(bundle.getInt("opacity", 128));
        dateFormat = bundle.getString("dateFormat", defaultDateFormat);
        playbackSpeed = bundle.getInt("playbackSpeed", 10);
        previewLastFrames = bundle.getInt("previewLastFrames", 12);
        numSkins = bundle.getInt("numSkins", 3);
        focusMode = bundle.getString("focusModeV2", FOCUS_AF_LOCK);
        focusBeforeCapture = bundle.getBoolean("focusBeforeCapture", false);
        aeLock = bundle.getBoolean("aeLock", false);
        manualFocusDistance = bundle.getFloat("manualFocusDistance", 0f);
        selectedLensId = bundle.getString("selectedLensId", "");
        imagePrefix = bundle.getString("imagePrefix", DEFAULT_IMAGE_PREFIX);
        sceneNumber = Math.max(1, bundle.getInt("sceneNumber", 1));

        onionSkinView.setOnionSkins(numSkins);
        onionSkinView.setOpacity();
        onionSkinView.updateBackground();
        onionSkinView.invalidate();
        syncOnionOpacitySliderUi();
        updatePlayLastButtonLabel();
        updateSceneButtonLabel();
        updateFocusUiState();
    }

    @Override
    public void onSaveInstanceState(Bundle bundle) {
        super.onSaveInstanceState(bundle);
        bundle.putString("dateFormat", dateFormat);
        bundle.putInt("buttonlignment", alignment);
        bundle.putInt("opacity", onionSkinView.getOpacity());
        bundle.putBoolean("stretch", stretch);
        bundle.putInt("numSkins", numSkins);
        bundle.putInt("playbackSpeed", playbackSpeed);
        bundle.putInt("previewLastFrames", previewLastFrames);
        bundle.putString("focusModeV2", focusMode);
        bundle.putBoolean("focusBeforeCapture", focusBeforeCapture);
        bundle.putBoolean("aeLock", aeLock);
        bundle.putFloat("manualFocusDistance", manualFocusDistance);
        bundle.putString("selectedLensId", selectedLensId);
        bundle.putString("imagePrefix", imagePrefix);
        bundle.putInt("sceneNumber", sceneNumber);
    }

    private Process launchLogcat() {
        try {
            File baseDir = getExternalFilesDir(null);
            if (baseDir == null) baseDir = getFilesDir();
            File filename = new File(baseDir, "stopmotion-logfile.log");
            filename.createNewFile();
            String cmd = "logcat -d -f " + filename.getAbsolutePath();
            return Runtime.getRuntime().exec(cmd);
        } catch (IOException e) {
            Log.w(LOGTAG, "Could not write logcat file", e);
            return null;
        }
    }

    private void initOnionskin(LinearLayout layoutOnionSkin, int skins) {
        layoutOnionSkin.removeAllViews();
        onionSkinView = new OnionSkinView(this, skins);

        onionSkinView.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (event.getAction() == MotionEvent.ACTION_DOWN) {
                    lastTouchX = event.getX();
                    lastTouchY = event.getY();
                }
                return false;
            }
        });

        onionSkinView.setOnClickListener(buttonClickListener);

        onionSkinView.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                if (previewingLastFrames) {
                    return true;
                }
                if (FOCUS_MANUAL.equals(focusMode)) {
                    setFocusModeAndUpdate(FOCUS_AF_LOCK);
                }
                triggerManualFocus(true, lastTouchX, lastTouchY, false);
                return true;
            }
        });

        layoutOnionSkin.addView(onionSkinView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        layoutOnionSkin.invalidate();
        onionSkinView.setOpacity();
        onionSkinView.updateBackground();
        onionSkinView.invalidate();
    }

    private void startBackgroundThread() {
        if (cameraBgThread == null) {
            cameraBgThread = new HandlerThread("Camera2Bg");
            cameraBgThread.start();
            cameraBgHandler = new Handler(cameraBgThread.getLooper());
        }
    }

    private void stopBackgroundThread() {
        if (cameraBgThread != null) {
            cameraBgThread.quitSafely();
            try {
                cameraBgThread.join(1000);
            } catch (InterruptedException ignored) {
            }
            cameraBgThread = null;
            cameraBgHandler = null;
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        stopLastFramesPreview();
        previewHandler.removeCallbacks(afTimeoutRunnable);
        if (displayListener != null) {
            DisplayManager dm = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
            if (dm != null) {
                dm.unregisterDisplayListener(displayListener);
            }
            displayListener = null;
        }
        closeCamera();
        stopBackgroundThread();
        save();
        Log.d(LOGTAG, "paused");
    }

    private void save() {
        SharedPreferences settings = getSharedPreferences(PREFS_NAME, 0);
        SharedPreferences.Editor editor = settings.edit();

        editor.putBoolean("stretch", stretch);
        editor.putInt("opacity", onionSkinView.getOpacity());
        editor.putInt("buttonlignment", alignment);
        editor.putString("savedPreviewSizeStr", savedPreviewSizeStr);
        editor.putString("savedPictureSizeStr", savedPictureSizeStr);
        editor.putString("dateFormat", dateFormat);
        editor.putInt("numSkins", numSkins);
        editor.putInt("playbackSpeed", playbackSpeed);
        editor.putInt("previewLastFrames", previewLastFrames);
        editor.putString("focusModeV2", focusMode);
        editor.putBoolean("focusBeforeCapture", focusBeforeCapture);
        editor.putBoolean("aeLock", aeLock);
        editor.putFloat("manualFocusDistance", manualFocusDistance);
        editor.putString("selectedLensId", selectedLensId);
        editor.putString("imagePrefix", imagePrefix);
        editor.putInt("sceneNumber", sceneNumber);
        editor.apply();

        process = launchLogcat();
    }

    @Override
    public void onResume() {
        super.onResume();
        Log.d(LOGTAG, "onResume");

        startBackgroundThread();

        DisplayManager dm = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        if (dm != null && displayListener == null) {
            displayListener = new DisplayManager.DisplayListener() {
                @Override
                public void onDisplayAdded(int displayId) {
                }

                @Override
                public void onDisplayRemoved(int displayId) {
                }

                @Override
                public void onDisplayChanged(int displayId) {
                    if (activeLens != null) {
                        int prevOrientation = displayOrientation;
                        updateOrientationState();
                        if (prevOrientation != displayOrientation) {
                            setStretch(stretch);
                        }
                    }
                }
            };
            dm.registerDisplayListener(displayListener, null);
        }

        load();

        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            ensureLensesDiscovered();
            if (surfaceReady && cameraDevice == null) {
                openCamera();
            }
        }

        onionSkinView.updateBackground();
        onionSkinView.invalidate();
    }

    private void load() {
        SharedPreferences settings = getSharedPreferences(PREFS_NAME, 0);

        stretch = settings.getBoolean("stretch", false);
        onionSkinView.setOpacity(settings.getInt("opacity", 128));
        savedPreviewSizeStr = settings.getString("savedPreviewSizeStr", "");
        savedPictureSizeStr = settings.getString("savedPictureSizeStr", "");
        numSkins = settings.getInt("numSkins", 3);
        playbackSpeed = Math.max(1, settings.getInt("playbackSpeed", 10));
        int savedPreviewFrames = settings.getInt("previewLastFrames", 12);
        previewLastFrames = (savedPreviewFrames <= 0) ? 0 : Math.min(MAX_IMAGES, savedPreviewFrames);
        alignment = settings.getInt("buttonlignment", R.id.rdoTL);
        focusMode = settings.getString("focusModeV2", FOCUS_AF_LOCK);
        focusBeforeCapture = settings.getBoolean("focusBeforeCapture", false);
        aeLock = settings.getBoolean("aeLock", false);
        manualFocusDistance = settings.getFloat("manualFocusDistance", 0f);
        selectedLensId = settings.getString("selectedLensId", "");
        dateFormat = settings.getString("dateFormat", defaultDateFormat);
        imagePrefix = settings.getString("imagePrefix", DEFAULT_IMAGE_PREFIX);
        sceneNumber = Math.max(1, settings.getInt("sceneNumber", 1));

        onionSkinView.setOnionSkins(numSkins);
        syncOnionOpacitySliderUi();
        updatePlayLastButtonLabel();
        updateSceneButtonLabel();
        updateFocusUiState();
    }

    private void ensureLensesDiscovered() {
        if (availableLenses.isEmpty()) {
            availableLenses = CameraLensInfo.discoverLenses(this);
        }
        CameraLensInfo chosen = null;
        if (!selectedLensId.isEmpty()) {
            for (CameraLensInfo info : availableLenses) {
                if (info.id.equals(selectedLensId)) {
                    chosen = info;
                    break;
                }
            }
        }
        if (chosen == null && !availableLenses.isEmpty()) {
            // Default to Rear 1x Wide (~24mm)
            int bestDiff = Integer.MAX_VALUE;
            for (CameraLensInfo info : availableLenses) {
                if (info.lensFacing == CameraCharacteristics.LENS_FACING_BACK) {
                    int diff = Math.abs(info.eq35mm - 24);
                    if (diff < bestDiff) {
                        bestDiff = diff;
                        chosen = info;
                    }
                }
            }
            if (chosen == null) {
                chosen = availableLenses.get(0);
            }
        }
        activeLens = chosen;
        if (activeLens != null) {
            selectedLensId = activeLens.id;
            updateLensButtonBadge();
            updateOrientationState();
        }
    }

    private void updateLensButtonBadge() {
        if (camButton != null && activeLens != null) {
            camButton.setText(activeLens.shortBadge);
        }
    }

    private void switchToLens(CameraLensInfo lens) {
        if (lens == null) return;
        selectedLensId = lens.id;
        activeLens = lens;
        activeFocusRegion = null;
        updateLensButtonBadge();
        save();

        closeCamera();
        if (surfaceReady && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            openCamera();
        }
        Toast.makeText(this, lens.label, Toast.LENGTH_SHORT).show();
    }

    private void cycleRearLens() {
        ensureLensesDiscovered();
        List<CameraLensInfo> rear = new ArrayList<>();
        for (CameraLensInfo l : availableLenses) {
            if (l.lensFacing == CameraCharacteristics.LENS_FACING_BACK) {
                rear.add(l);
            }
        }
        if (rear.size() <= 1) {
            showCameraLensPickerDialog();
            return;
        }
        int idx = 0;
        for (int i = 0; i < rear.size(); i++) {
            if (activeLens != null && rear.get(i).id.equals(activeLens.id)) {
                idx = (i + 1) % rear.size();
                break;
            }
        }
        switchToLens(rear.get(idx));
    }

    private void showCameraLensPickerDialog() {
        ensureLensesDiscovered();
        if (availableLenses.isEmpty()) {
            Toast.makeText(this, "No cameras detected", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[availableLenses.size()];
        int checked = 0;
        for (int i = 0; i < availableLenses.size(); i++) {
            CameraLensInfo info = availableLenses.get(i);
            labels[i] = info.label;
            if (activeLens != null && info.id.equals(activeLens.id)) {
                checked = i;
            }
        }
        new AlertDialog.Builder(this)
                .setTitle("Select Camera / Lens")
                .setSingleChoiceItems(labels, checked, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        dialog.dismiss();
                        switchToLens(availableLenses.get(which));
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showQuickFocusDialog() {
        final List<String> modes = new ArrayList<>();
        final List<String> labels = new ArrayList<>();
        if (activeLens == null || activeLens.supportsAutoFocus) {
            modes.add(FOCUS_AF_LOCK);
            labels.add("AF Lock (Recommended - stays locked)");
            if (activeLens == null || activeLens.supportsManualFocus) {
                modes.add(FOCUS_MANUAL);
                labels.add("Manual Focus (MF Slider)");
            }
            if (activeLens == null || activeLens.supportedAfModes.contains(CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)) {
                modes.add(FOCUS_CONTINUOUS);
                labels.add("Continuous AF (hunts on movement)");
            }
            if (activeLens != null && activeLens.supportedAfModes.contains(CameraMetadata.CONTROL_AF_MODE_MACRO)) {
                modes.add(FOCUS_MACRO);
                labels.add("Macro AF");
            }
        } else {
            Toast.makeText(this, "This lens has fixed focus", Toast.LENGTH_SHORT).show();
            return;
        }

        int checked = modes.indexOf(focusMode);
        final String[] labelArr = labels.toArray(new String[0]);

        new AlertDialog.Builder(this)
                .setTitle("Focus Mode")
                .setSingleChoiceItems(labelArr, checked, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        dialog.dismiss();
                        setFocusModeAndUpdate(modes.get(which));
                    }
                })
                .setNeutralButton(aeLock ? "Unlock Exposure" : "Lock Exposure (AE)", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        aeLock = !aeLock;
                        save();
                        updateRepeatingPreviewRequest();
                        Toast.makeText(StopmotionCamera.this, aeLock ? "Exposure locked" : "Exposure unlocked", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void setFocusModeAndUpdate(String newMode) {
        if (FOCUS_MANUAL.equals(newMode) && activeLens != null && activeLens.supportsManualFocus) {
            // Seed manual focus from last measured AF distance so transitioning from AF Lock -> MF stays in focus!
            if (lastMeasuredFocusDistance > 0f) {
                manualFocusDistance = Math.min(activeLens.minimumFocusDistance, lastMeasuredFocusDistance);
            } else if (manualFocusDistance <= 0f) {
                manualFocusDistance = Math.min(activeLens.minimumFocusDistance, 2.0f);
            }
        }
        focusMode = newMode;
        save();
        updateFocusUiState();
        updateRepeatingPreviewRequest();
        Toast.makeText(this, "Focus: " + getFriendlyFocusName(focusMode), Toast.LENGTH_SHORT).show();
    }

    private String getFriendlyFocusName(String mode) {
        if (FOCUS_AF_LOCK.equals(mode)) return "AF Lock";
        if (FOCUS_MANUAL.equals(mode)) return "Manual (MF)";
        if (FOCUS_CONTINUOUS.equals(mode)) return "Continuous";
        if (FOCUS_MACRO.equals(mode)) return "Macro";
        return mode;
    }

    private void updateFocusUiState() {
        if (afButton != null) {
            if (FOCUS_MANUAL.equals(focusMode)) {
                afButton.setText("MF");
            } else if (FOCUS_CONTINUOUS.equals(focusMode)) {
                afButton.setText("CAF");
            } else {
                afButton.setText("AF");
            }
        }
        if (manualFocusBar != null) {
            boolean showMf = FOCUS_MANUAL.equals(focusMode) && (activeLens == null || activeLens.supportsManualFocus);
            manualFocusBar.setVisibility(showMf ? View.VISIBLE : View.GONE);
            if (showMf && activeLens != null && activeLens.minimumFocusDistance > 0f) {
                float clamped = Math.max(0f, Math.min(activeLens.minimumFocusDistance, manualFocusDistance));
                manualFocusDistance = clamped;
                int progress = Math.round((float) Math.sqrt(clamped / activeLens.minimumFocusDistance) * 1000f);
                seekManualFocus.setProgress(Math.max(0, Math.min(1000, progress)));
                updateManualFocusReadout();
                manualFocusBar.bringToFront();
            }
        }
    }

    private void updateManualFocusReadout() {
        if (txtManualFocusVal == null) return;
        if (manualFocusDistance <= 0.05f) {
            txtManualFocusVal.setText("∞");
        } else {
            float cm = 100f / manualFocusDistance;
            if (cm >= 100f) {
                txtManualFocusVal.setText(String.format(Locale.US, "%.1fm", cm / 100f));
            } else {
                txtManualFocusVal.setText(Math.round(cm) + "cm");
            }
        }
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        menu.clear();
        return createMenu(menu);
    }

    private void showMainPopupMenu() {
        PopupMenu popup = new PopupMenu(this, testButton);
        if (!createMenu(popup.getMenu())) {
            openOptionsMenu();
            return;
        }
        popup.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem item) {
                if (item.hasSubMenu()) {
                    return false;
                }
                return onOptionsItemSelected(item);
            }
        });
        popup.show();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item == null || item.getTitle() == null) {
            return false;
        }

        String title = item.getTitle().toString();
        boolean success = false;

        if (item.getGroupId() == GROUPID_LENS) {
            for (CameraLensInfo info : availableLenses) {
                if (info.label.equals(title)) {
                    switchToLens(info);
                    success = true;
                    break;
                }
            }
            invalidateOptionsMenu();
            closeOptionsMenu();
            return success;

        } else if (item.getGroupId() == GROUPID_PREVIEW) {
            success = applyPreviewSizeSelection(title);
            invalidateOptionsMenu();
            closeOptionsMenu();
            Toast.makeText(this, "SET PREVIEW " + success, Toast.LENGTH_SHORT).show();

        } else if (item.getGroupId() == GROUPID_PICTURE) {
            success = applyPictureSizeSelection(title);
            invalidateOptionsMenu();
            closeOptionsMenu();
            Toast.makeText(this, "SET PICTURE " + success, Toast.LENGTH_SHORT).show();

        } else if (item.getGroupId() == GROUPID_ASPECT) {
            setAspectLock(title);
            invalidateOptionsMenu();
            closeOptionsMenu();
            Toast.makeText(this, "Aspect: " + aspectLock, Toast.LENGTH_SHORT).show();

        } else if (item.getGroupId() == GROUPID_FOCUS) {
            if ("AF Lock (Fixed until AF tap)".equals(title)) {
                setFocusModeAndUpdate(FOCUS_AF_LOCK);
            } else if ("Manual Focus (MF Slider)".equals(title)) {
                setFocusModeAndUpdate(FOCUS_MANUAL);
            } else if ("Continuous AF".equals(title)) {
                setFocusModeAndUpdate(FOCUS_CONTINUOUS);
            } else if ("Macro AF".equals(title)) {
                setFocusModeAndUpdate(FOCUS_MACRO);
            } else if (title.startsWith("Exposure Lock")) {
                aeLock = !aeLock;
                save();
                updateRepeatingPreviewRequest();
                Toast.makeText(this, aeLock ? "Exposure locked" : "Exposure unlocked", Toast.LENGTH_SHORT).show();
            }
            invalidateOptionsMenu();
            closeOptionsMenu();

        } else if (item.getGroupId() == GROUPID_PREVIEW_FRAMES) {
            if ("Custom...".equals(title)) {
                showCustomPreviewFramesDialog();
            } else if ("All".equals(title)) {
                setPreviewLastFramesCount(0);
            } else {
                try {
                    String numStr = title.split(" ")[0];
                    setPreviewLastFramesCount(Integer.parseInt(numStr));
                } catch (Exception ignored) {
                }
            }
            invalidateOptionsMenu();
            closeOptionsMenu();

        } else if (item.getGroupId() == GROUPID_OTHER) {
            stopLastFramesPreview();
            if (title.equals(BUTTON_TOGGLE_STRETCH)) {
                setStretch(!stretch);
            } else if (title.equals(SHOW_LAST_PREVIEW)) {
                startLastFramesPreview();
                return true;
            } else if (title.equals(LOAD_ONION_SKINS)) {
                showLoadOnionSkinsDialog();
                return true;
            } else if (title.equals(EXPORT_SHARE_FRAMES)) {
                new FrameExportDialog(this, getAlbumStorageDir()).show();
                return true;
            } else if (title.equals(SHOW_RUSHES)) {
                onionSkinView.setActivated(false);
                currentDirectory = getAlbumStorageDir();

                RushesDialog dialog = new RushesDialog(this);
                dialog.setPlayBackSpeed(playbackSpeed);
                dialog.setCurrentDirectory(currentDirectory);
                dialog.setOnionSkinView(onionSkinView);
                dialog.setPictureSize(pictureSize);
                dialog.setAlbumStorageDir(getAlbumStorageDir(true));
                dialog.show();
                onionSkinView.setActivated(true);
            } else if (title.equals(IMAGE_PREFIX_SCENE)) {
                showPrefixAndSceneDialog();
                return true;
            } else if (title.equals(CHANGE_DATE_FORMAT)) {
                onionSkinView.setActivated(false);
                getSettingsDialog().show();
                onionSkinView.invalidate();
                setSize();
                setStretch();
                onionSkinView.setActivated(true);
            }
            save();
        }

        onionSkinView.invalidate();
        bringOverlayControlsToFront();
        return success;
    }

    private Dialog getSettingsDialog() {
        return new Dialog(this) {
            @Override
            protected void onCreate(Bundle savedInstanceState) {
                super.onCreate(savedInstanceState);
                requestWindowFeature(Window.FEATURE_NO_TITLE);
                getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                        WindowManager.LayoutParams.FLAG_FULLSCREEN);
                setContentView(R.layout.stopmotion_settings_panel);

                final TextView showSkinNums = findViewById(R.id.txtNumSkins);
                showSkinNums.setText(String.valueOf(onionSkinView.getNumSkins()));

                SeekBar seekBar = findViewById(R.id.seekBar);
                seekBar.setMax(255);
                seekBar.setProgress(onionSkinView.getOpacity());
                seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                    @Override
                    public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                        applyOnionOpacity(progress, true);
                    }

                    @Override
                    public void onStartTrackingTouch(SeekBar seekBar) {
                    }

                    @Override
                    public void onStopTrackingTouch(SeekBar seekBar) {
                        save();
                    }
                });

                CheckBox chkFocusCapture = findViewById(R.id.chkFocusBeforeCapture);
                chkFocusCapture.setChecked(focusBeforeCapture);
                chkFocusCapture.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        focusBeforeCapture = isChecked;
                        save();
                    }
                });

                CheckBox chkAe = findViewById(R.id.chkAeLock);
                if (chkAe != null) {
                    chkAe.setChecked(aeLock);
                    chkAe.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                        @Override
                        public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                            aeLock = isChecked;
                            save();
                            updateRepeatingPreviewRequest();
                        }
                    });
                }

                final EditText editText = findViewById(R.id.editFormat);
                editText.setClickable(true);
                editText.setEnabled(true);
                editText.setText(dateFormat);

                findViewById(R.id.button).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dateFormat = editText.getText().toString();
                    }
                });

                findViewById(R.id.defaultDateButton).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        editText.setText(defaultDateFormat);
                    }
                });

                findViewById(R.id.defaultDateButton2).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        editText.setText(defaultDateFormat + "-Scene-001");
                    }
                });

                final EditText editPrefix = findViewById(R.id.editImagePrefix);
                final TextView txtScene = findViewById(R.id.txtSceneNumber);
                final TextView txtPreview = findViewById(R.id.txtFilenamePreview);
                final Runnable refreshPrefixPreview = new Runnable() {
                    @Override
                    public void run() {
                        if (txtScene != null) {
                            txtScene.setText(String.format(Locale.US, SCENE_NUMBER_FORMAT, Math.max(1, sceneNumber)));
                        }
                        if (txtPreview != null) {
                            txtPreview.setText(getCurrentImageFullPrefix() + "000.jpg");
                        }
                    }
                };
                if (editPrefix != null) {
                    editPrefix.setText(imagePrefix);
                    editPrefix.addTextChangedListener(new TextWatcher() {
                        @Override
                        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                        }

                        @Override
                        public void onTextChanged(CharSequence s, int start, int before, int count) {
                        }

                        @Override
                        public void afterTextChanged(Editable s) {
                            imagePrefix = s.toString();
                            refreshPrefixPreview.run();
                            save();
                        }
                    });
                }
                View btnSceneMinus = findViewById(R.id.btnSceneMinus);
                if (btnSceneMinus != null) {
                    btnSceneMinus.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            if (sceneNumber > 1) {
                                sceneNumber--;
                                refreshPrefixPreview.run();
                                updateSceneButtonLabel();
                                save();
                            }
                        }
                    });
                }
                View btnScenePlus = findViewById(R.id.btnScenePlus);
                if (btnScenePlus != null) {
                    btnScenePlus.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            sceneNumber++;
                            refreshPrefixPreview.run();
                            updateSceneButtonLabel();
                            save();
                        }
                    });
                }
                refreshPrefixPreview.run();

                findViewById(R.id.btnSkinPlus).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        onionSkinView.skinsInc();
                        numSkins = onionSkinView.getNumSkins();
                        showSkinNums.setText(String.valueOf(numSkins));
                    }
                });

                findViewById(R.id.btnSkinMinusButton).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        onionSkinView.skinsDec();
                        numSkins = onionSkinView.getNumSkins();
                        showSkinNums.setText(String.valueOf(numSkins));
                    }
                });

                findViewById(R.id.btnClearSkins).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        onionSkinView.skinsClear();
                    }
                });

                Button btnLoadSkins = findViewById(R.id.btnLoadSkins);
                if (btnLoadSkins != null) {
                    btnLoadSkins.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            dismiss();
                            showLoadOnionSkinsDialog();
                        }
                    });
                }

                final TextView txtPreviewFrames = findViewById(R.id.txtPreviewLastFrames);
                txtPreviewFrames.setText(previewLastFrames == 0 ? "All" : String.valueOf(previewLastFrames));
                findViewById(R.id.btnPreviewFramesMinus).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        int next = (previewLastFrames == 0) ? 50 : Math.max(0, previewLastFrames - 1);
                        setPreviewLastFramesCount(next);
                        txtPreviewFrames.setText(previewLastFrames == 0 ? "All" : String.valueOf(previewLastFrames));
                    }
                });
                findViewById(R.id.btnPreviewFramesPlus).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        int next = (previewLastFrames == 0) ? 2 : (previewLastFrames >= 60 ? 0 : previewLastFrames + 1);
                        setPreviewLastFramesCount(next);
                        txtPreviewFrames.setText(previewLastFrames == 0 ? "All" : String.valueOf(previewLastFrames));
                    }
                });

                final TextView txtPreviewFps = findViewById(R.id.txtPreviewFps);
                txtPreviewFps.setText(String.valueOf(playbackSpeed));
                SeekBar seekPreviewFps = findViewById(R.id.seekPreviewFps);
                seekPreviewFps.setMin(1);
                seekPreviewFps.setMax(MAX_FPS);
                seekPreviewFps.setProgress(Math.max(1, Math.min(MAX_FPS, playbackSpeed)));
                seekPreviewFps.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                    @Override
                    public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                        playbackSpeed = Math.max(1, progress);
                        txtPreviewFps.setText(String.valueOf(playbackSpeed));
                    }

                    @Override
                    public void onStartTrackingTouch(SeekBar seekBar) {
                    }

                    @Override
                    public void onStopTrackingTouch(SeekBar seekBar) {
                        save();
                    }
                });

                final RadioGroup alignmentGroup = findViewById(R.id.radiogroup);
                alignmentGroup.check(alignment);

                final RadioButton tr = findViewById(R.id.rdoTR);
                tr.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        if (isChecked) {
                            alignment = R.id.rdoTR;
                            alignmentGroup.check(R.id.rdoTR);
                            save();
                            setSize();
                        }
                    }
                });

                final RadioButton tl = findViewById(R.id.rdoTL);
                tl.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        if (isChecked) {
                            alignment = R.id.rdoTL;
                            alignmentGroup.check(R.id.rdoTL);
                            save();
                            setSize();
                        }
                    }
                });

                final RadioButton br = findViewById(R.id.rdoBR);
                br.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        if (isChecked) {
                            alignment = R.id.rdoBR;
                            alignmentGroup.check(R.id.rdoBR);
                            save();
                            setSize();
                        }
                    }
                });

                final RadioButton bl = findViewById(R.id.rdoBL);
                bl.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        if (isChecked) {
                            alignment = R.id.rdoBL;
                            alignmentGroup.check(R.id.rdoBL);
                            save();
                            setSize();
                        }
                    }
                });
            }
        };
    }

    public void setStretch() {
        setStretch(this.stretch);
    }

    public void setStretch(boolean stretch) {
        this.stretch = stretch;
        if (previewSize != null) setSize(previewSize.getWidth(), previewSize.getHeight());
        onionSkinView.invalidate();
    }

    private void chooseInitialSizesForActiveLens() {
        if (activeLens == null) return;
        Size[] picSizes = activeLens.pictureSizes;
        Size[] prevSizes = activeLens.previewSizes;

        pictureSize = matchSavedOrDefaultPictureSize(picSizes, savedPictureSizeStr);
        if (pictureSize != null) {
            currentPictureSize = formatSizeEntry(pictureSize);
            savedPictureSizeStr = pictureSize.getWidth() + "x" + pictureSize.getHeight();
        }

        previewSize = matchSavedOrDefaultPreviewSize(prevSizes, savedPreviewSizeStr, pictureSize);
        if (previewSize != null) {
            currentPreviewSize = formatSizeEntry(previewSize);
            savedPreviewSizeStr = previewSize.getWidth() + "x" + previewSize.getHeight();
        }
    }

    private Size matchSavedOrDefaultPictureSize(Size[] sizes, String savedDim) {
        if (sizes == null || sizes.length == 0) return new Size(1920, 1080);
        if (savedDim != null && !savedDim.isEmpty()) {
            for (Size s : sizes) {
                if ((s.getWidth() + "x" + s.getHeight()).equals(savedDim)) {
                    return s;
                }
            }
        }
        // Prefer <= 12MP (4096x3072) 16:9 or 4:3 for crisp stop-motion speed & memory
        for (Size s : sizes) {
            if (s.getWidth() <= 4096 && s.getHeight() <= 3072) {
                return s;
            }
        }
        return sizes[0];
    }

    private boolean sameAspectRatio(Size a, Size b) {
        if (a == null || b == null || a.getHeight() <= 0 || b.getHeight() <= 0) return true;
        float ra = (float) a.getWidth() / a.getHeight();
        float rb = (float) b.getWidth() / b.getHeight();
        return Math.abs(ra - rb) < 0.05f;
    }

    private Size matchBestSizeWithAspect(Size[] sizes, Size target, int maxW, int maxH) {
        if (sizes == null || sizes.length == 0) return target;
        for (Size s : sizes) {
            if (s.getWidth() <= maxW && s.getHeight() <= maxH && sameAspectRatio(s, target)) {
                return s;
            }
        }
        for (Size s : sizes) {
            if (sameAspectRatio(s, target)) {
                return s;
            }
        }
        return sizes[0];
    }

    private Size matchSavedOrDefaultPreviewSize(Size[] sizes, String savedDim, Size targetPicture) {
        if (sizes == null || sizes.length == 0) return new Size(1920, 1080);
        if (savedDim != null && !savedDim.isEmpty()) {
            for (Size s : sizes) {
                if ((s.getWidth() + "x" + s.getHeight()).equals(savedDim) && sameAspectRatio(s, targetPicture)) {
                    return s;
                }
            }
        }
        Size matched = matchBestSizeWithAspect(sizes, targetPicture, 1920, 1440);
        if (matched != null) return matched;
        for (Size s : sizes) {
            if (s.getWidth() <= 1920 && s.getHeight() <= 1440) {
                return s;
            }
        }
        return sizes[0];
    }

    private String formatSizeEntry(Size s) {
        return s.getWidth() + "x" + s.getHeight() + " | " + String.format(Locale.US, "%.3f", (float) s.getWidth() / Math.max(1, s.getHeight()));
    }

    private boolean applyPreviewSizeSelection(String title) {
        if (activeLens == null) return false;
        for (Size s : activeLens.previewSizes) {
            String dim = s.getWidth() + "x" + s.getHeight();
            if (title.startsWith(dim)) {
                previewSize = s;
                savedPreviewSizeStr = dim;
                currentPreviewSize = formatSizeEntry(s);
                if (!sameAspectRatio(pictureSize, previewSize)) {
                    Size matchedPic = matchBestSizeWithAspect(activeLens.pictureSizes, previewSize, 4096, 3072);
                    if (matchedPic != null) {
                        pictureSize = matchedPic;
                        savedPictureSizeStr = matchedPic.getWidth() + "x" + matchedPic.getHeight();
                        currentPictureSize = formatSizeEntry(matchedPic);
                        Toast.makeText(this, "Picture size matched to " + savedPictureSizeStr + " for alignment", Toast.LENGTH_SHORT).show();
                    }
                }
                save();
                updateSurfaceAndSessionForSizeChange();
                return true;
            }
        }
        return false;
    }

    private boolean applyPictureSizeSelection(String title) {
        if (activeLens == null) return false;
        for (Size s : activeLens.pictureSizes) {
            String dim = s.getWidth() + "x" + s.getHeight();
            if (title.startsWith(dim)) {
                pictureSize = s;
                savedPictureSizeStr = dim;
                currentPictureSize = formatSizeEntry(s);
                if (!sameAspectRatio(previewSize, pictureSize)) {
                    Size matchedPrev = matchBestSizeWithAspect(activeLens.previewSizes, pictureSize, 1920, 1440);
                    if (matchedPrev != null) {
                        previewSize = matchedPrev;
                        savedPreviewSizeStr = matchedPrev.getWidth() + "x" + matchedPrev.getHeight();
                        currentPreviewSize = formatSizeEntry(matchedPrev);
                    }
                }
                save();
                updateSurfaceAndSessionForSizeChange();
                return true;
            }
        }
        return false;
    }

    private void updateSurfaceAndSessionForSizeChange() {
        if (surfaceHolder != null && previewSize != null) {
            surfaceHolder.setFixedSize(previewSize.getWidth(), previewSize.getHeight());
            setSize(previewSize.getWidth(), previewSize.getHeight());
        }
        recreateCaptureSession();
    }

    private void recreateCaptureSession() {
        if (cameraDevice == null || !surfaceReady) return;
        closeCaptureSessionOnly();
        createCameraPreviewSession();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        surfaceReady = true;
        if (cameraDevice == null && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            openCamera();
        }
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        surfaceReady = true;
        if (cameraDevice == null && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            openCamera();
        }
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceReady = false;
        closeCamera();
    }

    public boolean createMenu(Menu menu) {
        menu.clear();
        ensureLensesDiscovered();
        if (activeLens == null) {
            return false;
        }

        int order = 0;
        menu.add(GROUPID_OTHER, Menu.NONE, order++, BUTTON_TOGGLE_STRETCH);
        menu.add(GROUPID_OTHER, Menu.NONE, order++, CHANGE_DATE_FORMAT);
        menu.add(GROUPID_OTHER, Menu.NONE, order++, IMAGE_PREFIX_SCENE);
        menu.add(GROUPID_OTHER, Menu.NONE, order++, SHOW_LAST_PREVIEW);
        menu.add(GROUPID_OTHER, Menu.NONE, order++, SHOW_RUSHES);
        menu.add(GROUPID_OTHER, Menu.NONE, order++, LOAD_ONION_SKINS);
        menu.add(GROUPID_OTHER, Menu.NONE, order++, EXPORT_SHARE_FRAMES);

        SubMenu smLens = menu.addSubMenu(GROUPID_LENS, ITEMID_LENS, order++, "Camera (" + activeLens.shortBadge + ")");
        for (CameraLensInfo info : availableLenses) {
            MenuItem mi = smLens.add(GROUPID_LENS, Menu.NONE, order++, info.label);
            mi.setCheckable(true);
            if (info.id.equals(activeLens.id)) {
                mi.setChecked(true);
            }
        }

        String framesTitle = "Preview Frames (" + (previewLastFrames == 0 ? "All" : previewLastFrames) + ")";
        SubMenu smPreviewFrames = menu.addSubMenu(GROUPID_PREVIEW_FRAMES, ITEMID_PREVIEW_FRAMES, order++, framesTitle);
        for (int preset : PREVIEW_FRAME_PRESETS) {
            String label = (preset == 0) ? "All" : (preset + " frames");
            MenuItem mi = smPreviewFrames.add(GROUPID_PREVIEW_FRAMES, Menu.NONE, order++, label);
            mi.setCheckable(true);
            if (previewLastFrames == preset) {
                mi.setChecked(true);
            }
        }
        smPreviewFrames.add(GROUPID_PREVIEW_FRAMES, Menu.NONE, order++, "Custom...");

        SubMenu smFocus = menu.addSubMenu(GROUPID_FOCUS, ITEMID_FOCUS, order++, "Focus (" + getFriendlyFocusName(focusMode) + ")");
        if (activeLens.supportsAutoFocus) {
            MenuItem afLockItem = smFocus.add(GROUPID_FOCUS, Menu.NONE, order++, "AF Lock (Fixed until AF tap)");
            afLockItem.setCheckable(true);
            afLockItem.setChecked(FOCUS_AF_LOCK.equals(focusMode));

            if (activeLens.supportsManualFocus) {
                MenuItem mfItem = smFocus.add(GROUPID_FOCUS, Menu.NONE, order++, "Manual Focus (MF Slider)");
                mfItem.setCheckable(true);
                mfItem.setChecked(FOCUS_MANUAL.equals(focusMode));
            }
            if (activeLens.supportedAfModes.contains(CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)) {
                MenuItem contItem = smFocus.add(GROUPID_FOCUS, Menu.NONE, order++, "Continuous AF");
                contItem.setCheckable(true);
                contItem.setChecked(FOCUS_CONTINUOUS.equals(focusMode));
            }
            if (activeLens.supportedAfModes.contains(CameraMetadata.CONTROL_AF_MODE_MACRO)) {
                MenuItem macroItem = smFocus.add(GROUPID_FOCUS, Menu.NONE, order++, "Macro AF");
                macroItem.setCheckable(true);
                macroItem.setChecked(FOCUS_MACRO.equals(focusMode));
            }
        }
        MenuItem aeItem = smFocus.add(GROUPID_FOCUS, Menu.NONE, order++, "Exposure Lock (AE)");
        aeItem.setCheckable(true);
        aeItem.setChecked(aeLock);

        SubMenu sm1 = menu.addSubMenu(GROUPID_PREVIEW, ITEMID_PREVIEW, order++, "Preview Size");
        for (Size size : activeLens.previewSizes) {
            String aspect = String.format(Locale.US, "%.3f", (float) size.getWidth() / Math.max(1, size.getHeight()));
            String text = size.getWidth() + "x" + size.getHeight() + " | " + aspect;
            if (aspectLock.equals("None") || aspect.equals(getAspectLock())) {
                MenuItem mi = sm1.add(GROUPID_PREVIEW, Menu.NONE, order++, text);
                mi.setCheckable(true);
                if (text.equals(currentPreviewSize)) mi.setChecked(true);
            }
        }

        SubMenu sm2 = menu.addSubMenu(GROUPID_PICTURE, ITEMID_PICTURE, order++, "Picture Size");
        for (Size size : activeLens.pictureSizes) {
            String aspect = String.format(Locale.US, "%.3f", (float) size.getWidth() / Math.max(1, size.getHeight()));
            String text = size.getWidth() + "x" + size.getHeight() + " | " + aspect;
            if (aspectLock.equals("None") || aspect.equals(getAspectLock())) {
                MenuItem mi = sm2.add(GROUPID_PICTURE, Menu.NONE, order++, text);
                mi.setCheckable(true);
                if (text.equals(currentPictureSize)) mi.setChecked(true);
            }
        }

        SubMenu sm3 = menu.addSubMenu(GROUPID_ASPECT, ITEMID_ASPECT, order++, "Aspect Lock");
        sm3.add(GROUPID_ASPECT, Menu.NONE, order++, "None");
        ArrayList<String> listAspects = new ArrayList<>();
        for (Size size : activeLens.pictureSizes) {
            String text = String.format(Locale.US, "%.3f", (float) size.getWidth() / Math.max(1, size.getHeight()));
            if (!listAspects.contains(text)) {
                listAspects.add(text);
                MenuItem mi = sm3.add(GROUPID_ASPECT, Menu.NONE, order++, text);
                mi.setCheckable(true);
                if (getAspectLock().equals(text)) mi.setChecked(true);
            }
        }

        return true;
    }

    private String getAspectLock() {
        return aspectLock;
    }

    private void setAspectLock(String val) {
        aspectLock = val;
    }

    public void setSize() {
        if (previewSize != null) {
            setSize(previewSize.getWidth(), previewSize.getHeight());
        } else {
            setSize(lastGoodWidth, lastGoodHeight);
        }
    }

    public void setSize(int width, int height) {
        int measuredHeight = 0;
        int measuredWidth = 0;
        if (surfaceView.getParent() instanceof View) {
            View parent = (View) surfaceView.getParent();
            measuredWidth = parent.getWidth();
            measuredHeight = parent.getHeight();
        }
        if (measuredWidth <= 0 || measuredHeight <= 0) {
            DisplayMetrics displayMetrics = new DisplayMetrics();
            getWindowManager().getDefaultDisplay().getMetrics(displayMetrics);
            measuredHeight = displayMetrics.heightPixels;
            measuredWidth = displayMetrics.widthPixels;
        }

        if (width <= 0 || height <= 0) {
            width = measuredWidth;
            height = measuredHeight;
        }

        boolean isPortrait = (displayOrientation == 90 || displayOrientation == 270);
        if (isPortrait && width > height) {
            int tmp = width;
            width = height;
            height = tmp;
        }

        float asp = (float) width / height;
        float dev_asp = (float) measuredWidth / measuredHeight;

        if (stretch || width > measuredWidth || height > measuredHeight) {
            if (asp > dev_asp) {
                width = measuredWidth;
                height = (int) ((float) measuredWidth / asp);
            } else if (asp < dev_asp) {
                height = measuredHeight;
                width = (int) (asp * measuredHeight);
            } else {
                height = measuredHeight;
                width = measuredWidth;
            }
        }

        RelativeLayout.LayoutParams surfaceParams = new RelativeLayout.LayoutParams(width, height);
        surfaceParams.addRule(RelativeLayout.CENTER_HORIZONTAL);
        surfaceParams.addRule(RelativeLayout.CENTER_VERTICAL);

        RelativeLayout.LayoutParams onionParams = new RelativeLayout.LayoutParams(width, height);
        onionParams.addRule(RelativeLayout.CENTER_HORIZONTAL);
        onionParams.addRule(RelativeLayout.CENTER_VERTICAL);

        surfaceView.setLayoutParams(surfaceParams);
        surfaceView.invalidate();

        layoutOnionSkin.setLayoutParams(onionParams);
        onionSkinView.updateBackground();
        onionSkinView.requestLayout();
        onionSkinView.invalidate();
        layoutOnionSkin.invalidate();

        RelativeLayout.LayoutParams params = new RelativeLayout.LayoutParams(150, 150);
        RelativeLayout.LayoutParams afParams = new RelativeLayout.LayoutParams(150, 150);
        RelativeLayout.LayoutParams playParams = new RelativeLayout.LayoutParams(175, 150);
        RelativeLayout.LayoutParams camParams = new RelativeLayout.LayoutParams(165, 150);
        RelativeLayout.LayoutParams sceneParams = new RelativeLayout.LayoutParams(165, 150);

        if (alignment == R.id.rdoBL) {
            params.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM, RelativeLayout.TRUE);
            params.addRule(RelativeLayout.ALIGN_PARENT_LEFT, RelativeLayout.TRUE);
            afParams.addRule(RelativeLayout.RIGHT_OF, R.id.testButton);
            afParams.addRule(RelativeLayout.ALIGN_BOTTOM, R.id.testButton);
            playParams.addRule(RelativeLayout.RIGHT_OF, R.id.afButton);
            playParams.addRule(RelativeLayout.ALIGN_BOTTOM, R.id.testButton);
            camParams.addRule(RelativeLayout.RIGHT_OF, R.id.playLastButton);
            camParams.addRule(RelativeLayout.ALIGN_BOTTOM, R.id.testButton);
            sceneParams.addRule(RelativeLayout.RIGHT_OF, R.id.camButton);
            sceneParams.addRule(RelativeLayout.ALIGN_BOTTOM, R.id.testButton);
        } else if (alignment == R.id.rdoBR) {
            params.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM, RelativeLayout.TRUE);
            params.addRule(RelativeLayout.ALIGN_PARENT_RIGHT, RelativeLayout.TRUE);
            afParams.addRule(RelativeLayout.LEFT_OF, R.id.testButton);
            afParams.addRule(RelativeLayout.ALIGN_BOTTOM, R.id.testButton);
            playParams.addRule(RelativeLayout.LEFT_OF, R.id.afButton);
            playParams.addRule(RelativeLayout.ALIGN_BOTTOM, R.id.testButton);
            camParams.addRule(RelativeLayout.LEFT_OF, R.id.playLastButton);
            camParams.addRule(RelativeLayout.ALIGN_BOTTOM, R.id.testButton);
            sceneParams.addRule(RelativeLayout.LEFT_OF, R.id.camButton);
            sceneParams.addRule(RelativeLayout.ALIGN_BOTTOM, R.id.testButton);
        } else if (alignment == R.id.rdoTR) {
            params.addRule(RelativeLayout.ALIGN_PARENT_TOP, RelativeLayout.TRUE);
            params.addRule(RelativeLayout.ALIGN_PARENT_RIGHT, RelativeLayout.TRUE);
            afParams.addRule(RelativeLayout.LEFT_OF, R.id.testButton);
            afParams.addRule(RelativeLayout.ALIGN_TOP, R.id.testButton);
            playParams.addRule(RelativeLayout.LEFT_OF, R.id.afButton);
            playParams.addRule(RelativeLayout.ALIGN_TOP, R.id.testButton);
            camParams.addRule(RelativeLayout.LEFT_OF, R.id.playLastButton);
            camParams.addRule(RelativeLayout.ALIGN_TOP, R.id.testButton);
            sceneParams.addRule(RelativeLayout.LEFT_OF, R.id.camButton);
            sceneParams.addRule(RelativeLayout.ALIGN_TOP, R.id.testButton);
        } else {
            params.addRule(RelativeLayout.ALIGN_PARENT_TOP, RelativeLayout.TRUE);
            params.addRule(RelativeLayout.ALIGN_PARENT_LEFT, RelativeLayout.TRUE);
            afParams.addRule(RelativeLayout.RIGHT_OF, R.id.testButton);
            afParams.addRule(RelativeLayout.ALIGN_TOP, R.id.testButton);
            playParams.addRule(RelativeLayout.RIGHT_OF, R.id.afButton);
            playParams.addRule(RelativeLayout.ALIGN_TOP, R.id.testButton);
            camParams.addRule(RelativeLayout.RIGHT_OF, R.id.playLastButton);
            camParams.addRule(RelativeLayout.ALIGN_TOP, R.id.testButton);
            sceneParams.addRule(RelativeLayout.RIGHT_OF, R.id.camButton);
            sceneParams.addRule(RelativeLayout.ALIGN_TOP, R.id.testButton);
        }

        if (testButton != null) testButton.setLayoutParams(params);
        if (afButton != null) afButton.setLayoutParams(afParams);
        if (playLastButton != null) playLastButton.setLayoutParams(playParams);
        if (camButton != null) camButton.setLayoutParams(camParams);
        if (sceneButton != null) sceneButton.setLayoutParams(sceneParams);

        if (onionOpacityBar != null && onionOpacityBar.getLayoutParams() instanceof RelativeLayout.LayoutParams) {
            RelativeLayout.LayoutParams opacityParams = (RelativeLayout.LayoutParams) onionOpacityBar.getLayoutParams();
            if (alignment == R.id.rdoBL || alignment == R.id.rdoBR) {
                opacityParams.bottomMargin = 162;
            } else {
                opacityParams.bottomMargin = Math.round(10 * getResources().getDisplayMetrics().density);
            }
            onionOpacityBar.setLayoutParams(opacityParams);
        }

        bringOverlayControlsToFront();

        lastGoodHeight = height;
        lastGoodWidth = width;
    }

    private void bringOverlayControlsToFront() {
        if (testButton != null) testButton.bringToFront();
        if (afButton != null) afButton.bringToFront();
        if (playLastButton != null) playLastButton.bringToFront();
        if (camButton != null) camButton.bringToFront();
        if (sceneButton != null) sceneButton.bringToFront();
        if (onionOpacityBar != null && onionOpacityBar.getVisibility() == View.VISIBLE) {
            onionOpacityBar.bringToFront();
        }
        if (manualFocusBar != null && manualFocusBar.getVisibility() == View.VISIBLE) {
            manualFocusBar.bringToFront();
        }
    }

    private void applyOnionOpacity(int opacityValue, boolean updateSeekBar) {
        if (onionSkinView == null) return;
        onionSkinView.setOpacity(opacityValue);
        onionSkinView.updateBackground();
        onionSkinView.invalidate();
        if (updateSeekBar && seekOnionOpacity != null) {
            seekOnionOpacity.setProgress(onionSkinView.getOpacity());
        }
        updateOnionOpacityPercentLabel(onionSkinView.getOpacity());
    }

    private void syncOnionOpacitySliderUi() {
        if (onionSkinView == null) return;
        int op = onionSkinView.getOpacity();
        if (seekOnionOpacity != null) {
            seekOnionOpacity.setProgress(op);
        }
        updateOnionOpacityPercentLabel(op);
    }

    private void updateOnionOpacityPercentLabel(int opacityValue) {
        if (txtBlendPercent != null) {
            int pct = Math.round(opacityValue * 100f / 255f);
            txtBlendPercent.setText(pct + "%");
        }
    }

    public File getAlbumStorageDir() {
        return getAlbumStorageDir(false);
    }

    private File resolveAlbumStorageDirNoUi() {
        String albumName;
        try {
            albumName = "Stopmotion-" + (new SimpleDateFormat(dateFormat, Locale.US).format(new Date()));
        } catch (Exception ex) {
            albumName = "Stopmotion-" + (new SimpleDateFormat(defaultDateFormat, Locale.US).format(new Date()));
        }
        File picturesBase = SessionFramesHelper.getPicturesBaseDir(this);
        File file = new File(picturesBase, albumName);
        if (!file.exists() && !file.mkdirs()) {
            Log.d(LOGTAG, "couldn't create " + albumName);
        }
        File fileSubfolder = new File(picturesBase, albumName + THUMBNAIL_SUBFOLDER);
        if (!fileSubfolder.exists() && !fileSubfolder.mkdirs()) {
            Log.d(LOGTAG, "couldn't create " + albumName + THUMBNAIL_SUBFOLDER);
        }
        return file;
    }

    public File getAlbumStorageDir(boolean termux) {
        String albumName = "Stopmotion-";
        try {
            albumName = "Stopmotion-" + (new SimpleDateFormat(dateFormat, Locale.US).format(new Date()));
        } catch (Exception ex) {
            getSettingsDialog().show();
            setSize();
            setStretch();
        }

        File picturesBase = SessionFramesHelper.getPicturesBaseDir(this);
        File file = new File(picturesBase, albumName);
        if (!file.exists() && !file.mkdirs()) {
            Log.d(LOGTAG, "couldn't create " + albumName);
        }

        File fileSubfolder = new File(picturesBase, albumName + THUMBNAIL_SUBFOLDER);
        if (!fileSubfolder.exists() && !fileSubfolder.mkdirs()) {
            Log.d(LOGTAG, "couldn't create " + albumName + THUMBNAIL_SUBFOLDER);
        }

        return termux ? new File(file.getAbsolutePath()) : file;
    }

    private void updateOrientationState() {
        int rotation = getWindowManager().getDefaultDisplay().getRotation();
        int degrees = 0;
        if (rotation == Surface.ROTATION_90) {
            degrees = 90;
        } else if (rotation == Surface.ROTATION_180) {
            degrees = 180;
        } else if (rotation == Surface.ROTATION_270) {
            degrees = 270;
        }
        int sensorOrientation = (activeLens != null) ? activeLens.sensorOrientation : 90;
        boolean isFront = (activeLens != null && activeLens.lensFacing == CameraCharacteristics.LENS_FACING_FRONT);
        if (isFront) {
            displayOrientation = (sensorOrientation + degrees) % 360;
            jpegRotation = (sensorOrientation + degrees) % 360;
        } else {
            displayOrientation = (sensorOrientation - degrees + 360) % 360;
            jpegRotation = (sensorOrientation - degrees + 360) % 360;
        }
    }

    private MeteringRectangle calculateFocusMeteringRect(float viewX, float viewY, int viewW, int viewH) {
        if (cameraManager == null || activeLens == null || viewW <= 0 || viewH <= 0) return null;
        try {
            String charId = (activeLens.physicalCameraId != null && !activeLens.useZoomFallback)
                    ? activeLens.physicalCameraId : activeLens.openCameraId;
            CameraCharacteristics chars = cameraManager.getCameraCharacteristics(charId);
            Rect activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            if (activeArray == null) return null;

            float nx = Math.max(0f, Math.min(1f, viewX / viewW));
            float ny = Math.max(0f, Math.min(1f, viewY / viewH));

            int rotation = getWindowManager().getDefaultDisplay().getRotation();
            int deviceDegrees = 0;
            if (rotation == Surface.ROTATION_90) deviceDegrees = 90;
            else if (rotation == Surface.ROTATION_180) deviceDegrees = 180;
            else if (rotation == Surface.ROTATION_270) deviceDegrees = 270;

            boolean isFront = activeLens.lensFacing == CameraCharacteristics.LENS_FACING_FRONT;
            int cwSensorRot = isFront
                    ? (360 - ((activeLens.sensorOrientation + deviceDegrees) % 360)) % 360
                    : (activeLens.sensorOrientation - deviceDegrees + 360) % 360;
            if (isFront) {
                nx = 1f - nx;
            }

            float sx = nx;
            float sy = ny;
            if (cwSensorRot == 90) {
                sx = ny;
                sy = 1f - nx;
            } else if (cwSensorRot == 180) {
                sx = 1f - nx;
                sy = 1f - ny;
            } else if (cwSensorRot == 270) {
                sx = 1f - ny;
                sy = nx;
            }

            int cx = activeArray.left + Math.round(sx * activeArray.width());
            int cy = activeArray.top + Math.round(sy * activeArray.height());
            int half = Math.max(40, Math.min(activeArray.width(), activeArray.height()) / 12);

            int left = Math.max(activeArray.left, Math.min(activeArray.right - half * 2, cx - half));
            int top = Math.max(activeArray.top, Math.min(activeArray.bottom - half * 2, cy - half));
            return new MeteringRectangle(left, top, half * 2, half * 2, MeteringRectangle.METERING_WEIGHT_MAX);
        } catch (Exception ex) {
            Log.w(LOGTAG, "Failed computing metering rectangle", ex);
            return null;
        }
    }

    private void triggerManualFocus(boolean useTouchArea, float viewX, float viewY, boolean captureAfter) {
        if (cameraDevice == null || captureSession == null || previewRequestBuilder == null || activeLens == null) {
            if (captureAfter) {
                captureStillPictureNow();
            }
            return;
        }
        if (!activeLens.supportsAutoFocus) {
            if (captureAfter) {
                captureStillPictureNow();
            } else {
                Toast.makeText(this, "This lens has fixed focus", Toast.LENGTH_SHORT).show();
            }
            return;
        }

        if (useTouchArea && onionSkinView != null && onionSkinView.getWidth() > 0 && onionSkinView.getHeight() > 0) {
            activeFocusRegion = calculateFocusMeteringRect(viewX, viewY, onionSkinView.getWidth(), onionSkinView.getHeight());
            activeReticleX = viewX;
            activeReticleY = viewY;
        } else if (onionSkinView != null) {
            activeFocusRegion = null;
            activeReticleX = onionSkinView.getWidth() / 2f;
            activeReticleY = onionSkinView.getHeight() / 2f;
        }

        if (onionSkinView != null && activeReticleX >= 0f) {
            onionSkinView.showFocusReticle(activeReticleX, activeReticleY, OnionSkinView.FOCUS_STATE_FOCUSING);
        }

        try {
            afTriggerPending = true;
            captureAfterAfPending = captureAfter;

            // Cancel any previous AF lock first
            CaptureRequest.Builder cancelBuilder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            cancelBuilder.addTarget(surfaceHolder.getSurface());
            applyCommonParameters(cancelBuilder);
            cancelBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_CANCEL);
            captureSession.capture(cancelBuilder.build(), null, cameraBgHandler);

            // Start AF scan
            applyCommonParameters(previewRequestBuilder);
            CaptureRequest.Builder triggerBuilder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            triggerBuilder.addTarget(surfaceHolder.getSurface());
            applyCommonParameters(triggerBuilder);
            triggerBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START);

            captureSession.setRepeatingRequest(previewRequestBuilder.build(), repeatingCaptureCallback, cameraBgHandler);
            captureSession.capture(triggerBuilder.build(), repeatingCaptureCallback, cameraBgHandler);

            previewHandler.removeCallbacks(afTimeoutRunnable);
            previewHandler.postDelayed(afTimeoutRunnable, 1800);
        } catch (Exception ex) {
            Log.w(LOGTAG, "Manual AF trigger failed", ex);
            afTriggerPending = false;
            if (captureAfterAfPending) {
                captureAfterAfPending = false;
                captureStillPictureNow();
            }
        }
    }

    private final CameraCaptureSession.CaptureCallback repeatingCaptureCallback = new CameraCaptureSession.CaptureCallback() {
        @Override
        public void onCaptureCompleted(CameraCaptureSession session, CaptureRequest request, TotalCaptureResult result) {
            Float dist = result.get(CaptureResult.LENS_FOCUS_DISTANCE);
            if (dist != null && dist >= 0f) {
                lastMeasuredFocusDistance = dist;
            }

            if (!afTriggerPending) return;

            Integer afState = result.get(CaptureResult.CONTROL_AF_STATE);
            if (afState == null) return;

            if (afState == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED
                    || afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED) {
                afTriggerPending = false;
                previewHandler.removeCallbacks(afTimeoutRunnable);
                final boolean takePhoto = captureAfterAfPending;
                captureAfterAfPending = false;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (onionSkinView != null && activeReticleX >= 0f) {
                            onionSkinView.showFocusReticle(activeReticleX, activeReticleY, OnionSkinView.FOCUS_STATE_LOCKED);
                        }
                        if (!takePhoto) {
                            Toast.makeText(StopmotionCamera.this, "Focused & locked", Toast.LENGTH_SHORT).show();
                        }
                    }
                });
                if (takePhoto) {
                    captureStillPictureNow();
                }
            } else if (afState == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED
                    || afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_UNFOCUSED) {
                afTriggerPending = false;
                previewHandler.removeCallbacks(afTimeoutRunnable);
                final boolean takePhoto = captureAfterAfPending;
                captureAfterAfPending = false;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (onionSkinView != null && activeReticleX >= 0f) {
                            onionSkinView.showFocusReticle(activeReticleX, activeReticleY, OnionSkinView.FOCUS_STATE_FAILED);
                        }
                        if (!takePhoto) {
                            Toast.makeText(StopmotionCamera.this, "Focus uncertain (try MF or tap farther)", Toast.LENGTH_SHORT).show();
                        }
                    }
                });
                if (takePhoto) {
                    captureStillPictureNow();
                }
            }
        }
    };

    private void applyCommonParameters(CaptureRequest.Builder builder) {
        if (builder == null || activeLens == null) return;
        builder.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO);
        builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON);
        builder.set(CaptureRequest.FLASH_MODE, CameraMetadata.FLASH_MODE_OFF);
        builder.set(CaptureRequest.CONTROL_AE_LOCK, aeLock);
        builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF);

        if ((activeLens.zoomOnlyMode || activeLens.useZoomFallback) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, activeLens.zoomRatio);
            } catch (Exception ignored) {
            }
        }

        if (!activeLens.supportsAutoFocus) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF);
        } else if (FOCUS_MANUAL.equals(focusMode) && activeLens.supportsManualFocus) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF);
            float dist = Math.max(0f, Math.min(activeLens.minimumFocusDistance, manualFocusDistance));
            builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, dist);
        } else if (FOCUS_CONTINUOUS.equals(focusMode)
                && activeLens.supportedAfModes.contains(CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
        } else if (FOCUS_MACRO.equals(focusMode)
                && activeLens.supportedAfModes.contains(CameraMetadata.CONTROL_AF_MODE_MACRO)) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_MACRO);
        } else if (activeLens.supportedAfModes.contains(CameraMetadata.CONTROL_AF_MODE_AUTO)) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO);
        } else {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
        }

        if (activeFocusRegion != null && !FOCUS_MANUAL.equals(focusMode)) {
            MeteringRectangle[] regions = new MeteringRectangle[]{activeFocusRegion};
            try {
                builder.set(CaptureRequest.CONTROL_AF_REGIONS, regions);
                builder.set(CaptureRequest.CONTROL_AE_REGIONS, regions);
            } catch (Exception ignored) {
            }
        }
    }

    private void updateRepeatingPreviewRequest() {
        if (cameraDevice == null || captureSession == null || previewRequestBuilder == null) return;
        try {
            applyCommonParameters(previewRequestBuilder);
            captureSession.setRepeatingRequest(previewRequestBuilder.build(), repeatingCaptureCallback, cameraBgHandler);
        } catch (Exception ex) {
            Log.w(LOGTAG, "Failed updating repeating preview request", ex);
        }
    }

    private void openCamera() {
        if (cameraDevice != null || cameraOpening || cameraManager == null) return;
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return;
        ensureLensesDiscovered();
        if (activeLens == null) return;

        startBackgroundThread();
        chooseInitialSizesForActiveLens();
        updateOrientationState();
        updateFocusUiState();

        if (surfaceHolder != null && previewSize != null) {
            surfaceHolder.setFixedSize(previewSize.getWidth(), previewSize.getHeight());
            setSize(previewSize.getWidth(), previewSize.getHeight());
        }

        try {
            if (!cameraOpenCloseLock.tryAcquire(2500, TimeUnit.MILLISECONDS)) {
                Log.w(LOGTAG, "Timed out waiting to lock camera opening");
                return;
            }
            cameraOpening = true;
            cameraManager.openCamera(activeLens.openCameraId, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice camera) {
                    cameraDevice = camera;
                    cameraOpening = false;
                    cameraOpenCloseLock.release();
                    createCameraPreviewSession();
                }

                @Override
                public void onDisconnected(CameraDevice camera) {
                    cameraOpening = false;
                    cameraDevice = null;
                    previewing = false;
                    cameraOpenCloseLock.release();
                    camera.close();
                }

                @Override
                public void onError(CameraDevice camera, int error) {
                    cameraOpening = false;
                    cameraDevice = null;
                    previewing = false;
                    cameraOpenCloseLock.release();
                    camera.close();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(StopmotionCamera.this, "Camera error: " + error, Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            }, cameraBgHandler);
        } catch (Exception ex) {
            cameraOpening = false;
            cameraOpenCloseLock.release();
            Log.e(LOGTAG, "Failed to open camera2", ex);
            Toast.makeText(this, "Could not open camera: " + ex.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void createCameraPreviewSession() {
        if (cameraDevice == null || !surfaceReady || surfaceHolder == null || activeLens == null) return;

        try {
            if (imageReader != null) {
                imageReader.close();
            }
            Size picSz = (pictureSize != null) ? pictureSize : new Size(1920, 1080);
            imageReader = ImageReader.newInstance(picSz.getWidth(), picSz.getHeight(), ImageFormat.JPEG, 2);
            imageReader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                @Override
                public void onImageAvailable(ImageReader reader) {
                    Image image = null;
                    byte[] bytes = null;
                    try {
                        image = reader.acquireNextImage();
                        if (image != null) {
                            ByteBuffer buffer = image.getPlanes()[0].getBuffer();
                            bytes = new byte[buffer.remaining()];
                            buffer.get(bytes);
                        }
                    } catch (Exception ex) {
                        Log.e(LOGTAG, "Error reading captured image", ex);
                    } finally {
                        if (image != null) {
                            image.close();
                        }
                    }
                    if (bytes != null) {
                        handleCapturedJpegBytes(bytes);
                    } else {
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                takingPicture = false;
                            }
                        });
                    }
                }
            }, cameraBgHandler);

            final Surface previewSurface = surfaceHolder.getSurface();
            if (previewSurface == null || !previewSurface.isValid()) return;

            previewRequestBuilder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            previewRequestBuilder.addTarget(previewSurface);

            CameraCaptureSession.StateCallback sessionCallback = new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(CameraCaptureSession session) {
                    if (cameraDevice == null) return;
                    captureSession = session;
                    previewing = true;
                    updateRepeatingPreviewRequest();
                }

                @Override
                public void onConfigureFailed(CameraCaptureSession session) {
                    if (activeLens != null && activeLens.physicalCameraId != null && !activeLens.useZoomFallback) {
                        Log.w(LOGTAG, "Physical camera session failed for " + activeLens.physicalCameraId + ", falling back to zoom ratio " + activeLens.zoomRatio);
                        activeLens.useZoomFallback = true;
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                createCameraPreviewSession();
                            }
                        });
                        return;
                    }
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(StopmotionCamera.this, "Camera configuration failed", Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            };

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    && activeLens.physicalCameraId != null
                    && !activeLens.useZoomFallback) {
                try {
                    OutputConfiguration previewConfig = new OutputConfiguration(previewSurface);
                    previewConfig.setPhysicalCameraId(activeLens.physicalCameraId);
                    OutputConfiguration captureConfig = new OutputConfiguration(imageReader.getSurface());
                    captureConfig.setPhysicalCameraId(activeLens.physicalCameraId);

                    SessionConfiguration sessionConfig = new SessionConfiguration(
                            SessionConfiguration.SESSION_REGULAR,
                            Arrays.asList(previewConfig, captureConfig),
                            new java.util.concurrent.Executor() {
                                @Override
                                public void execute(Runnable command) {
                                    if (cameraBgHandler != null) {
                                        cameraBgHandler.post(command);
                                    } else {
                                        command.run();
                                    }
                                }
                            },
                            sessionCallback);
                    cameraDevice.createCaptureSession(sessionConfig);
                    return;
                } catch (IllegalArgumentException ex) {
                    Log.w(LOGTAG, "Physical camera session unsupported, falling back to zoom ratio", ex);
                    activeLens.useZoomFallback = true;
                }
            }

            cameraDevice.createCaptureSession(
                    Arrays.asList(previewSurface, imageReader.getSurface()),
                    sessionCallback,
                    cameraBgHandler);
        } catch (Exception ex) {
            Log.e(LOGTAG, "Failed creating capture session", ex);
        }
    }

    private void closeCaptureSessionOnly() {
        previewing = false;
        if (captureSession != null) {
            try {
                captureSession.close();
            } catch (Exception ignored) {
            }
            captureSession = null;
        }
        if (imageReader != null) {
            try {
                imageReader.close();
            } catch (Exception ignored) {
            }
            imageReader = null;
        }
    }

    private void closeCamera() {
        try {
            cameraOpenCloseLock.acquire();
            cameraOpening = false;
            closeCaptureSessionOnly();
            if (cameraDevice != null) {
                cameraDevice.close();
                cameraDevice = null;
            }
        } catch (InterruptedException e) {
            Log.w(LOGTAG, "Interrupted while closing camera", e);
        } finally {
            cameraOpenCloseLock.release();
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (activeLens != null) {
            updateOrientationState();
            setStretch(stretch);
        }
    }

    private boolean checkRequiredPermissions() {
        boolean cameraOk = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        boolean writeOk = checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        boolean readOk = checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        return cameraOk && writeOk && readOk;
    }

    @Override
    public void onStart() {
        super.onStart();

        if (checkRequiredPermissions()) {
            ensureLensesDiscovered();
            if (surfaceReady && cameraDevice == null) {
                openCamera();
            }
        } else if (!permissionRequested) {
            permissionRequested = true;
            requestPermissions(new String[]{
                    Manifest.permission.CAMERA,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE,
                    Manifest.permission.READ_EXTERNAL_STORAGE
            }, REQUEST_CAMERA_PERMISSION);
        }

        new CountDownTimer(2000, 200) {
            @Override
            public void onFinish() {
                if (!isFinishing() && !isDestroyed()) {
                    setStretch(stretch);
                }
            }

            @Override
            public void onTick(long millisUntilFinished) {
            }
        }.start();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_CAMERA_PERMISSION) {
            if (checkRequiredPermissions()) {
                ensureLensesDiscovered();
                load();
                if (surfaceReady) {
                    openCamera();
                }
            } else {
                Toast.makeText(this, "Camera and Storage permissions are required for full operation", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void updatePlayLastButtonLabel() {
        if (playLastButton == null) return;
        if (previewingLastFrames) {
            playLastButton.setText(R.string.stop_last_button);
        } else {
            String suffix = (previewLastFrames == 0) ? "All" : String.valueOf(previewLastFrames);
            playLastButton.setText(getString(R.string.play_last_button) + suffix);
        }
    }

    public static String sanitizeFilePrefix(String raw) {
        if (raw == null) return "";
        return raw.replaceAll("[\\\\/:*?\"<>|\\r\\n]", "_").trim();
    }

    private String getCurrentImageFullPrefix() {
        String clean = sanitizeFilePrefix(imagePrefix);
        return clean + String.format(Locale.US, SCENE_NUMBER_FORMAT, Math.max(1, sceneNumber)) + "_";
    }

    private String buildNextFrameBaseName(File targetDir) {
        final String fullPrefix = getCurrentImageFullPrefix();
        int maxOrdinal = -1;
        String[] existing = targetDir.list(new FilenameFilter() {
            @Override
            public boolean accept(File dir, String filename) {
                return filename.startsWith(fullPrefix) && filename.endsWith(".jpg");
            }
        });
        if (existing != null) {
            for (String name : existing) {
                String mid = name.substring(fullPrefix.length(), name.length() - 4);
                try {
                    int val = Integer.parseInt(mid);
                    if (val > maxOrdinal) {
                        maxOrdinal = val;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
        int nextOrdinal = maxOrdinal + 1;
        return fullPrefix + String.format(Locale.US, ORDINAL_NUMBER_FORMAT, nextOrdinal);
    }

    private void updateSceneButtonLabel() {
        if (sceneButton == null) return;
        sceneButton.setText("S" + String.format(Locale.US, SCENE_NUMBER_FORMAT, Math.max(1, sceneNumber)) + "+");
    }

    private void incrementSceneNumber() {
        sceneNumber = Math.max(1, sceneNumber) + 1;
        save();
        updateSceneButtonLabel();
        Toast.makeText(this, "Scene " + String.format(Locale.US, SCENE_NUMBER_FORMAT, sceneNumber)
                + " (" + getCurrentImageFullPrefix() + "000.jpg)", Toast.LENGTH_SHORT).show();
    }

    private void showPrefixAndSceneDialog() {
        float density = getResources().getDisplayMetrics().density;
        int pad = (int) (16 * density);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(pad, pad / 2, pad, 0);

        TextView lblPrefix = new TextView(this);
        lblPrefix.setText("Custom Prefix:");
        container.addView(lblPrefix);

        final EditText inputPrefix = new EditText(this);
        inputPrefix.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        inputPrefix.setHint(getString(R.string.hint_image_prefix));
        inputPrefix.setText(imagePrefix);
        inputPrefix.setSelection(inputPrefix.getText().length());
        container.addView(inputPrefix);

        TextView lblScene = new TextView(this);
        lblScene.setText("Scene Number:");
        lblScene.setPadding(0, (int) (10 * density), 0, 0);
        container.addView(lblScene);

        final EditText inputScene = new EditText(this);
        inputScene.setInputType(InputType.TYPE_CLASS_NUMBER);
        inputScene.setText(String.valueOf(Math.max(1, sceneNumber)));
        container.addView(inputScene);

        final TextView previewText = new TextView(this);
        previewText.setPadding(0, (int) (10 * density), 0, 0);
        container.addView(previewText);

        final Runnable updateDialogPreview = new Runnable() {
            @Override
            public void run() {
                String clean = sanitizeFilePrefix(inputPrefix.getText().toString());
                int sc = Math.max(1, sceneNumber);
                try {
                    String sTxt = inputScene.getText().toString().trim();
                    if (!sTxt.isEmpty()) {
                        sc = Math.max(1, Integer.parseInt(sTxt));
                    }
                } catch (NumberFormatException ignored) {
                }
                previewText.setText("Next file: " + clean + String.format(Locale.US, SCENE_NUMBER_FORMAT, sc) + "_000.jpg");
            }
        };
        TextWatcher watcher = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateDialogPreview.run();
            }
        };
        inputPrefix.addTextChangedListener(watcher);
        inputScene.addTextChangedListener(watcher);
        updateDialogPreview.run();

        new AlertDialog.Builder(this)
                .setTitle("Image Prefix & Scene")
                .setView(container)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        imagePrefix = inputPrefix.getText().toString();
                        try {
                            String sTxt = inputScene.getText().toString().trim();
                            if (!sTxt.isEmpty()) {
                                sceneNumber = Math.max(1, Integer.parseInt(sTxt));
                            }
                        } catch (NumberFormatException ignored) {
                        }
                        save();
                        updateSceneButtonLabel();
                        Toast.makeText(StopmotionCamera.this,
                                "Prefix: " + getCurrentImageFullPrefix() + "000.jpg", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNeutralButton("Reset Scene 01", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        imagePrefix = inputPrefix.getText().toString();
                        sceneNumber = 1;
                        save();
                        updateSceneButtonLabel();
                        Toast.makeText(StopmotionCamera.this,
                                "Reset to " + getCurrentImageFullPrefix() + "000.jpg", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void setPreviewLastFramesCount(int count) {
        previewLastFrames = (count <= 0) ? 0 : Math.min(MAX_IMAGES, count);
        save();
        updatePlayLastButtonLabel();
        Toast.makeText(this, "Preview frames: " + (previewLastFrames == 0 ? "All" : previewLastFrames), Toast.LENGTH_SHORT).show();
    }

    private void showPreviewFramesCountDialog() {
        final String[] labels = new String[PREVIEW_FRAME_PRESETS.length + 1];
        int checked = -1;
        for (int i = 0; i < PREVIEW_FRAME_PRESETS.length; i++) {
            int preset = PREVIEW_FRAME_PRESETS[i];
            labels[i] = (preset == 0) ? "All frames" : (preset + " frames");
            if (previewLastFrames == preset) {
                checked = i;
            }
        }
        labels[PREVIEW_FRAME_PRESETS.length] = "Custom...";

        new AlertDialog.Builder(this)
                .setTitle("Video Preview Last Frames")
                .setSingleChoiceItems(labels, checked, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        dialog.dismiss();
                        if (which == PREVIEW_FRAME_PRESETS.length) {
                            showCustomPreviewFramesDialog();
                        } else {
                            setPreviewLastFramesCount(PREVIEW_FRAME_PRESETS[which]);
                            if (previewingLastFrames) {
                                stopLastFramesPreview();
                                startLastFramesPreview();
                            }
                        }
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showCustomPreviewFramesDialog() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setHint("Number of frames (e.g. 12)");
        if (previewLastFrames > 0) {
            input.setText(String.valueOf(previewLastFrames));
            input.setSelection(input.getText().length());
        }
        new AlertDialog.Builder(this)
                .setTitle("Custom Preview Frame Count")
                .setView(input)
                .setPositiveButton("Set", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String val = input.getText().toString().trim();
                        if (!val.isEmpty()) {
                            try {
                                int n = Integer.parseInt(val);
                                if (n >= 1) {
                                    setPreviewLastFramesCount(n);
                                    if (previewingLastFrames) {
                                        stopLastFramesPreview();
                                        startLastFramesPreview();
                                    }
                                }
                            } catch (NumberFormatException ignored) {
                            }
                        }
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void toggleLastFramesPreview() {
        if (previewingLastFrames) {
            stopLastFramesPreview();
        } else {
            startLastFramesPreview();
        }
    }

    private void startLastFramesPreview() {
        if (loadingLastFrames || previewingLastFrames) return;
        loadingLastFrames = true;
        final File sessionDir = getAlbumStorageDir();
        final int maxFrames = (previewLastFrames <= 0) ? MAX_IMAGES : previewLastFrames;
        final int fps = Math.max(1, playbackSpeed);

        new Thread(new Runnable() {
            @Override
            public void run() {
                File thumbDir = new File(sessionDir.getPath() + THUMBNAIL_SUBFOLDER);
                String[] thumbNames = thumbDir.list(new FilenameFilter() {
                    @Override
                    public boolean accept(File dir, String filename) {
                        return filename.endsWith(".thumb.jpg");
                    }
                });
                final List<Bitmap> decodedFrames = new ArrayList<>();
                if (thumbNames != null && thumbNames.length > 0) {
                    Arrays.sort(thumbNames);
                    int startIdx = Math.max(0, thumbNames.length - maxFrames);
                    for (int i = startIdx; i < thumbNames.length; i++) {
                        File f = new File(thumbDir, thumbNames[i]);
                        Bitmap bmp = BitmapFactory.decodeFile(f.getAbsolutePath());
                        if (bmp != null) {
                            decodedFrames.add(bmp);
                        }
                    }
                }

                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        loadingLastFrames = false;
                        if (isFinishing() || isDestroyed()) {
                            for (Bitmap bmp : decodedFrames) {
                                bmp.recycle();
                            }
                            return;
                        }
                        if (decodedFrames.isEmpty()) {
                            Toast.makeText(StopmotionCamera.this, "No frames captured yet", Toast.LENGTH_SHORT).show();
                            return;
                        }

                        lastFramesPreviewBitmaps.clear();
                        lastFramesPreviewBitmaps.addAll(decodedFrames);
                        lastFramesPreviewIndex = 0;
                        previewingLastFrames = true;
                        if (onionOpacityBar != null) {
                            onionOpacityBar.setVisibility(View.GONE);
                        }

                        updatePlayLastButtonLabel();

                        final long frameDelayMs = Math.max(16L, 1000L / fps);
                        previewTickRunnable = new Runnable() {
                            @Override
                            public void run() {
                                if (!previewingLastFrames || lastFramesPreviewBitmaps.isEmpty()) {
                                    return;
                                }
                                int total = lastFramesPreviewBitmaps.size();
                                if (lastFramesPreviewIndex >= total) {
                                    lastFramesPreviewIndex = 0;
                                }
                                Bitmap frame = lastFramesPreviewBitmaps.get(lastFramesPreviewIndex);
                                onionSkinView.setPreviewFrame(frame, lastFramesPreviewIndex, total, fps);
                                lastFramesPreviewIndex = (lastFramesPreviewIndex + 1) % total;
                                previewHandler.postDelayed(this, frameDelayMs);
                            }
                        };
                        previewHandler.post(previewTickRunnable);
                    }
                });
            }
        }).start();
    }

    private void stopLastFramesPreview() {
        previewingLastFrames = false;
        loadingLastFrames = false;
        if (previewTickRunnable != null) {
            previewHandler.removeCallbacks(previewTickRunnable);
            previewTickRunnable = null;
        }
        if (onionSkinView != null) {
            onionSkinView.clearPreviewFrame();
        }
        if (onionOpacityBar != null) {
            onionOpacityBar.setVisibility(View.VISIBLE);
            bringOverlayControlsToFront();
        }
        updatePlayLastButtonLabel();
        for (Bitmap bmp : lastFramesPreviewBitmaps) {
            if (bmp != null && !bmp.isRecycled()) {
                bmp.recycle();
            }
        }
        lastFramesPreviewBitmaps.clear();
    }

    private void showLoadOnionSkinsDialog() {
        String[] mainOptions = new String[]{
                "🖼 Pick Base Image from Gallery / Device Files...",
                "📁 Pick Specific Frame from a Session as Base...",
                "⏮ Load Last " + onionSkinView.getNumSkins() + " Frame(s) of a Session...",
                "🧹 Clear Onion Skin Overlay"
        };

        new AlertDialog.Builder(this)
                .setTitle("Onion Skin Base Overlay")
                .setItems(mainOptions, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            pickImageFromGallery();
                        } else if (which == 1) {
                            showPickFrameFromSessionDialog();
                        } else if (which == 2) {
                            showLoadSessionLastFramesDialog();
                        } else if (which == 3) {
                            if (onionSkinView != null) {
                                onionSkinView.skinsClear();
                                Toast.makeText(StopmotionCamera.this, "Onion skin overlay cleared", Toast.LENGTH_SHORT).show();
                            }
                        }
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    public void pickImageFromGallery() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        try {
            startActivityForResult(intent, REQUEST_PICK_IMAGE);
        } catch (Exception ex) {
            Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
            fallback.setType("image/*");
            startActivityForResult(Intent.createChooser(fallback, "Select Base Image"), REQUEST_PICK_IMAGE);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_PICK_IMAGE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            loadUriAsOnionSkinBase(uri);
        }
    }

    private void loadUriAsOnionSkinBase(Uri uri) {
        if (onionSkinView == null) return;
        try (InputStream inputStream = getContentResolver().openInputStream(uri)) {
            Bitmap raw = BitmapFactory.decodeStream(inputStream);
            if (raw == null) {
                Toast.makeText(this, "Could not decode selected image", Toast.LENGTH_SHORT).show();
                return;
            }
            Bitmap oriented = applyExifOrientationFromUri(raw, uri);
            onionSkinView.skinsClear();
            onionSkinView.setBmp(oriented);
            onionSkinView.updateBackground();
            Toast.makeText(this, "Loaded base image from gallery for onion skin overlay", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Log.e(LOGTAG, "Error loading image from URI", e);
            Toast.makeText(this, "Failed to load image: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private Bitmap applyExifOrientationFromUri(Bitmap bitmap, Uri uri) {
        try (InputStream inputStream = getContentResolver().openInputStream(uri)) {
            if (inputStream != null) {
                ExifInterface exif = new ExifInterface(inputStream);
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
            }
        } catch (Exception ex) {
            Log.w(LOGTAG, "Could not read EXIF orientation from URI", ex);
        }
        return bitmap;
    }

    private void showPickFrameFromSessionDialog() {
        final List<SessionFramesHelper.SessionInfo> sessions = SessionFramesHelper.listSessionsWithFrames(this);
        if (sessions.isEmpty()) {
            Toast.makeText(this, "No sessions with captured frames found", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[sessions.size()];
        for (int i = 0; i < sessions.size(); i++) {
            SessionFramesHelper.SessionInfo s = sessions.get(i);
            labels[i] = s.name + " (" + s.frameCount + " frame" + (s.frameCount == 1 ? "" : "s") + ")"
                    + (s.isOriginal ? " [original storage]" : "");
        }
        new AlertDialog.Builder(this)
                .setTitle("Select Session")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        final File sessionDir = sessions.get(which).dir;
                        final File[] frames = SessionFramesHelper.listMainFrames(sessionDir);
                        if (frames.length == 0) {
                            Toast.makeText(StopmotionCamera.this, "No frames in session", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        String[] frameLabels = new String[frames.length];
                        for (int f = 0; f < frames.length; f++) {
                            frameLabels[f] = "Frame #" + (f + 1) + " (" + frames[f].getName() + ")";
                        }
                        new AlertDialog.Builder(StopmotionCamera.this)
                                .setTitle(sessionDir.getName() + " - Select Base Frame")
                                .setItems(frameLabels, new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface d, int frameWhich) {
                                        Bitmap bmp = SessionFramesHelper.decodeThumbOrMain(sessionDir, frames[frameWhich], 1280);
                                        if (bmp != null) {
                                            onionSkinView.skinsClear();
                                            onionSkinView.setBmp(bmp);
                                            onionSkinView.updateBackground();
                                            Toast.makeText(StopmotionCamera.this, "Set Frame #" + (frameWhich + 1) + " as base image", Toast.LENGTH_SHORT).show();
                                        } else {
                                            Toast.makeText(StopmotionCamera.this, "Failed to load frame", Toast.LENGTH_SHORT).show();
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

    private void showLoadSessionLastFramesDialog() {
        final List<SessionFramesHelper.SessionInfo> sessions = SessionFramesHelper.listSessionsWithFrames(this);
        if (sessions.isEmpty()) {
            Toast.makeText(this, "No sessions with captured frames found", Toast.LENGTH_SHORT).show();
            return;
        }
        File activeDir = getAlbumStorageDir();
        String[] labels = new String[sessions.size()];
        for (int i = 0; i < sessions.size(); i++) {
            SessionFramesHelper.SessionInfo s = sessions.get(i);
            labels[i] = s.name + " (" + s.frameCount + " frame" + (s.frameCount == 1 ? "" : "s") + ")"
                    + (s.dir.equals(activeDir) ? " [current]" : "");
        }
        new AlertDialog.Builder(this)
                .setTitle("Load Last " + onionSkinView.getNumSkins() + " Frame(s) as Onion Skin")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        SessionFramesHelper.loadLastFramesIntoOnionSkin(
                                StopmotionCamera.this, sessions.get(which).dir, onionSkinView);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    public static void copy(File src, File dst) throws IOException {
        try (InputStream in = new FileInputStream(src); OutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[1024];
            int len;
            while ((len = in.read(buf)) > 0) {
                out.write(buf, 0, len);
            }
        }
    }
}
