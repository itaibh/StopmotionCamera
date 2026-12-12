package robin.stopmotion;

import android.content.Context;
import android.graphics.*;
import android.util.AttributeSet;
import android.util.Log;
import android.view.View;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Created by potterr on 13/07/2016.
 */
public class OnionSkinView extends View {

    private static String LOGTAG = "StopmotionCameraLog-Onionskin";

    private static int OPACITY_INCREMENT = 32;
    private static int SKINS_MIN_ALPHA = 40;

    private int numSkins = 3;
    private String timeupdate = ""; //"not set";
    private Bitmap _onionSkins[];

    /**
     *  opacity of the entire drawing, can be set in UI
     */
    private int opacity = 128;

    /**
     * controls whether skins should be drawn or not
     */
    private boolean activated = true;

    private Bitmap previewFrame = null;
    private int previewIndex = 0;
    private int previewTotal = 0;
    private int previewFps = 10;

    public static final int FOCUS_STATE_NONE = -1;
    public static final int FOCUS_STATE_FOCUSING = 0;
    public static final int FOCUS_STATE_LOCKED = 1;
    public static final int FOCUS_STATE_FAILED = 2;

    private float focusX = -1f;
    private float focusY = -1f;
    private int focusState = FOCUS_STATE_NONE;
    private final Runnable clearFocusReticleRunnable = new Runnable() {
        @Override
        public void run() {
            focusState = FOCUS_STATE_NONE;
            invalidate();
        }
    };

    private static final String PERSIST_DIR_NAME = "persisted_onion_skins";
    private final ExecutorService persistExecutor = Executors.newSingleThreadExecutor();
    private final AtomicInteger persistGen = new AtomicInteger(0);




    public OnionSkinView(Context context) {
        this(context, null);
    }

    public OnionSkinView(Context context, int skinsnum) {
        this(context, null);
    }

    public OnionSkinView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public OnionSkinView(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);

        Log.d(LOGTAG, "created Onionskin");
    }





    @Override
    public boolean isActivated() {
        return activated;
    }

    @Override
    public void setActivated(boolean activated) {
        if (!activated) Log.d(LOGTAG, "INACTIVE");
        this.activated = activated;
        if (activated) Log.d(LOGTAG, "ACTIVE");
    }


    public int getOpacity() {
        return opacity;
    }

    @Override
    public void invalidate() {

        super.invalidate();
        Log.d(LOGTAG, "Invalidated Onionskin");
    }

    public void increaseOpacity() {

        setOpacity(getOpacity() + OPACITY_INCREMENT);
        updateBackground();
        Log.d(LOGTAG, "increaseOpacity");
    }

    public void decreaseOpacity() {

        setOpacity(getOpacity() - OPACITY_INCREMENT);
        updateBackground();
        Log.d(LOGTAG, "decreaseOpacity");

    }

    public void setOpacity(int opacity) {
        if (opacity > 255) opacity = 255;
        if (opacity < 0) opacity = 0;
        this.opacity = opacity;

        Log.d(LOGTAG, "setOpactity " + opacity);
    }

    public void setOpacity() {
        setOpacity(opacity);
    }

    public void setBmp(Bitmap bmp) {

        if (bmp == null) return;
        if (_onionSkins == null || _onionSkins.length != numSkins) {
            initSkins();
        }

        this.timeupdate = (new Date()).toString() + " | " + bmp.getWidth() + " x " + bmp.getHeight();

        for (int ss = numSkins - 1; ss > 0; ss--) {
            _onionSkins[ss] = _onionSkins[ss - 1];
        }

        int targetW = Math.max(1, bmp.getWidth() / 2);
        int targetH = Math.max(1, bmp.getHeight() / 2);
        if (targetW > 1280) {
            targetH = Math.max(1, (targetH * 1280) / targetW);
            targetW = 1280;
        }
        _onionSkins[0] = Bitmap.createScaledBitmap(bmp, targetW, targetH, false);

        persistSkinsAsync();
        invalidate();
        Log.d(LOGTAG, "setBmp");
    }

    public void skinsInc() {
        Log.d(LOGTAG,"skins inc");
        setOnionSkins(this.numSkins+1);
    }
    public void skinsDec() {
        Log.d(LOGTAG,"skins dec");
        if (this.numSkins > 1) {
            setOnionSkins(this.numSkins-1);
        }
    }
    public void skinsClear() {
        Log.d(LOGTAG,"skins clear");
        persistGen.incrementAndGet();
        initSkins();
        deletePersistedSkinFiles();
        setOpacity();
        updateBackground();
        invalidate();
    }

    public void setOnionSkins(int skinsnum) {

        if (skinsnum < 1) skinsnum = 1;
        if (skinsnum == this.numSkins && _onionSkins != null) return;

        Bitmap[] oldSkins = _onionSkins;
        Bitmap[] tmpskins = new Bitmap[skinsnum];
        if (oldSkins != null) {
            int copyCount = Math.min(oldSkins.length, skinsnum);
            for (int bb = 0; bb < copyCount; bb++) {
                tmpskins[bb] = oldSkins[bb];
            }
        }

        this.numSkins = skinsnum;
        _onionSkins = tmpskins;
        if (oldSkins != null && skinsnum < oldSkins.length) {
            persistSkinsAsync();
        }

        Log.d(LOGTAG, "Number of _onionSkins is " + this.numSkins);
        invalidate();
    }

    private File getPersistDir() {
        return new File(getContext().getFilesDir(), PERSIST_DIR_NAME);
    }

    private void deletePersistedSkinFiles() {
        File dir = getPersistDir();
        if (!dir.exists()) return;
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.getName().startsWith("skin_") && f.getName().endsWith(".jpg")) {
                    f.delete();
                }
            }
        }
    }

    private void persistSkinsAsync() {
        final int gen = persistGen.incrementAndGet();
        final File dir = getPersistDir();
        final Bitmap[] snapshot;
        if (_onionSkins == null) {
            snapshot = new Bitmap[0];
        } else {
            snapshot = new Bitmap[_onionSkins.length];
            System.arraycopy(_onionSkins, 0, snapshot, 0, _onionSkins.length);
        }
        persistExecutor.execute(new Runnable() {
            @Override
            public void run() {
                writePersistedSkins(dir, snapshot, persistGen, gen);
            }
        });
    }

    private static void writePersistedSkins(File dir, Bitmap[] snapshot, AtomicInteger persistGen, int gen) {
        if (gen != persistGen.get()) return;
        if (!dir.exists() && !dir.mkdirs()) {
            Log.w(LOGTAG, "Could not create persisted_onion_skins dir");
            return;
        }
        for (int i = 0; i < snapshot.length; i++) {
            if (gen != persistGen.get()) return;
            Bitmap b = snapshot[i];
            File outFile = new File(dir, "skin_" + i + ".jpg");
            if (b != null && !b.isRecycled()) {
                File tmpFile = new File(dir, "skin_" + i + ".tmp");
                try (FileOutputStream fos = new FileOutputStream(tmpFile)) {
                    b.compress(Bitmap.CompressFormat.JPEG, 92, fos);
                    fos.flush();
                    if (outFile.exists()) {
                        outFile.delete();
                    }
                    tmpFile.renameTo(outFile);
                } catch (Exception e) {
                    Log.w(LOGTAG, "Failed persisting skin_" + i, e);
                    if (tmpFile.exists()) tmpFile.delete();
                }
            } else if (outFile.exists()) {
                outFile.delete();
            }
        }
        File[] existing = dir.listFiles();
        if (existing != null) {
            for (File f : existing) {
                String name = f.getName();
                if (name.startsWith("skin_") && name.endsWith(".jpg")) {
                    try {
                        int idx = Integer.parseInt(name.substring(5, name.length() - 4));
                        if (idx < 0 || idx >= snapshot.length) {
                            f.delete();
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
    }

    public void restorePersistedSkins() {
        final int expectedGen = persistGen.get();
        final int maxCount = Math.max(1, numSkins);
        final File dir = getPersistDir();
        persistExecutor.execute(new Runnable() {
            @Override
            public void run() {
                if (persistGen.get() != expectedGen) return;
                final List<Bitmap> restored = readPersistedSkins(dir, maxCount);
                if (restored.isEmpty()) return;
                post(new Runnable() {
                    @Override
                    public void run() {
                        if (persistGen.get() != expectedGen) {
                            for (Bitmap b : restored) {
                                if (b != null && !b.isRecycled()) b.recycle();
                            }
                            return;
                        }
                        if (_onionSkins == null || _onionSkins.length != numSkins) {
                            initSkins();
                        }
                        int count = Math.min(numSkins, restored.size());
                        for (int i = 0; i < count; i++) {
                            _onionSkins[i] = restored.get(i);
                        }
                        for (int i = count; i < restored.size(); i++) {
                            Bitmap extra = restored.get(i);
                            if (extra != null && !extra.isRecycled()) extra.recycle();
                        }
                        updateBackground();
                        invalidate();
                        Log.d(LOGTAG, "Restored " + count + " persisted onion skin(s)");
                    }
                });
            }
        });
    }

    private static List<Bitmap> readPersistedSkins(File dir, int maxCount) {
        List<Bitmap> restored = new ArrayList<>();
        if (!dir.exists() || !dir.isDirectory()) return restored;
        for (int i = 0; i < maxCount; i++) {
            File f = new File(dir, "skin_" + i + ".jpg");
            if (f.exists()) {
                Bitmap bmp = BitmapFactory.decodeFile(f.getAbsolutePath());
                if (bmp != null) {
                    restored.add(bmp);
                }
            }
        }
        return restored;
    }

    public void setPreviewFrame(Bitmap frame, int index, int total, int fps) {
        this.previewFrame = frame;
        this.previewIndex = index;
        this.previewTotal = total;
        this.previewFps = fps;
        setAlpha(1.0f);
        invalidate();
    }

    public void clearPreviewFrame() {
        this.previewFrame = null;
        this.previewIndex = 0;
        this.previewTotal = 0;
        updateBackground();
        invalidate();
    }

    public void showFocusReticle(float x, float y, int state) {
        removeCallbacks(clearFocusReticleRunnable);
        this.focusX = x;
        this.focusY = y;
        this.focusState = state;
        invalidate();
        if (state == FOCUS_STATE_LOCKED || state == FOCUS_STATE_FAILED) {
            postDelayed(clearFocusReticleRunnable, 1500);
        }
    }

    public void clearFocusReticle() {
        removeCallbacks(clearFocusReticleRunnable);
        this.focusState = FOCUS_STATE_NONE;
        invalidate();
    }

    public void updateBackground() {
        setAlpha(1.0f);
        invalidate();

        Log.d(LOGTAG, "updateBackground");
    }

    public void draw(Canvas canvas) {

        if (!activated) return;

        super.draw(canvas);

        if (previewFrame != null && !previewFrame.isRecycled()) {
            int vw = getWidth();
            int vh = getHeight();
            Paint bgPaint = new Paint();
            bgPaint.setColor(Color.BLACK);
            canvas.drawRect(0, 0, vw, vh, bgPaint);

            int bw = previewFrame.getWidth();
            int bh = previewFrame.getHeight();
            if (vw > 0 && vh > 0 && bw > 0 && bh > 0) {
                float r = (float) bw / bh;
                int drawW = vw;
                int drawH = (int) (vw / r);
                if (drawH > vh) {
                    drawH = vh;
                    drawW = (int) (vh * r);
                }
                int left = (vw - drawW) / 2;
                int top = (vh - drawH) / 2;
                Paint imgPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
                canvas.drawBitmap(previewFrame, new Rect(0, 0, bw, bh),
                        new Rect(left, top, left + drawW, top + drawH), imgPaint);
            }

            String hud = "PREVIEW " + (previewIndex + 1) + "/" + previewTotal + "  •  " + previewFps + " FPS  (tap to stop)";
            Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            textPaint.setColor(Color.WHITE);
            textPaint.setTextSize(34f);
            float textWidth = textPaint.measureText(hud);
            float padX = 24f;
            float boxLeft = Math.max(16f, (vw - textWidth) / 2f - padX);
            float boxTop = Math.max(16f, vh - 96f);
            float boxRight = Math.min(vw - 16f, boxLeft + textWidth + padX * 2);
            float boxBottom = boxTop + 60f;
            Paint pillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            pillPaint.setColor(Color.argb(170, 0, 0, 0));
            canvas.drawRoundRect(new RectF(boxLeft, boxTop, boxRight, boxBottom), 20f, 20f, pillPaint);
            canvas.drawText(hud, boxLeft + padX, boxBottom - 18f, textPaint);
            return;
        }

        //text paint
        Paint overDetailPaint = new Paint();
        overDetailPaint.setColor(Color.BLUE);
        overDetailPaint.setTextSize(30.0f);

        Paint underDetailPaint = new Paint();
        underDetailPaint.setColor(Color.WHITE);
        underDetailPaint.setTextSize(30.0f);
        underDetailPaint.setStrokeWidth(6.0f);

        int offset_skin_number = 36;

        //skin number text paint
        Paint overSkinPaint = new Paint();
        overSkinPaint.setColor(Color.BLACK);
        overSkinPaint.setTextSize(42.0f);
        overSkinPaint.setStrokeWidth(8.0f);

        //skin number text paint
        Paint underSkinPaint = new Paint();
        underSkinPaint.setColor(Color.WHITE);
        underSkinPaint.setTextSize(42.0f);
        underSkinPaint.setStrokeWidth(8.0f);

        canvas.drawARGB(0, 0, 0, 0);

        if (this.opacity > 0) {
            int presentCount = 0;
            if (_onionSkins != null) {
                for (int ss = 0; ss < numSkins && ss < _onionSkins.length; ss++) {
                    if (_onionSkins[ss] != null && !_onionSkins[ss].isRecycled()) {
                        presentCount++;
                    }
                }
            }

            if (presentCount > 0) {
                int saveCount = canvas.saveLayerAlpha(0, 0, getWidth(), getHeight(), this.opacity);
                canvas.drawColor(Color.BLACK);

                int drawnIndex = 0;
                int skinNumber = 0;
                for (int ss = Math.min(numSkins, _onionSkins.length) - 1; ss >= 0; ss--) {
                    Bitmap _bmp = _onionSkins[ss];
                    if (_bmp == null || _bmp.isRecycled()) {
                        continue;
                    }
                    skinNumber++;
                    int skinAlpha;
                    if (drawnIndex == 0) {
                        skinAlpha = 255;
                    } else if (drawnIndex == presentCount - 1) {
                        skinAlpha = 180;
                    } else {
                        skinAlpha = 140;
                    }
                    drawnIndex++;

                    Paint trans = new Paint();
                    trans.setAlpha(skinAlpha);
                    try {
                        drawOnionBitmapAligned(canvas, _bmp, getWidth(), getHeight(), trans);

                        canvas.drawText(String.valueOf(skinNumber), 42, 42 + (skinNumber * offset_skin_number), underSkinPaint);
                        canvas.drawText(String.valueOf(skinNumber), 40, 40 + (skinNumber * offset_skin_number), overSkinPaint);
                    } catch (Exception ex) {
                        Toast.makeText(OnionSkinView.this.getContext(), ex.getMessage(), Toast.LENGTH_LONG).show();
                    }
                }

                canvas.restoreToCount(saveCount);
            } else if (_onionSkins == null) {
                canvas.drawText("null array", 10, 50, overDetailPaint);
                Log.i("onion skins are null", LOGTAG);
                initSkins();
            }
        }

        if (focusState != FOCUS_STATE_NONE && focusX >= 0f && focusY >= 0f) {
            Paint reticlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            reticlePaint.setStyle(Paint.Style.STROKE);
            reticlePaint.setStrokeWidth(5f);
            if (focusState == FOCUS_STATE_LOCKED) {
                reticlePaint.setColor(Color.GREEN);
            } else if (focusState == FOCUS_STATE_FAILED) {
                reticlePaint.setColor(Color.RED);
            } else {
                reticlePaint.setColor(Color.YELLOW);
            }
            float half = 56f;
            canvas.drawRect(focusX - half, focusY - half, focusX + half, focusY + half, reticlePaint);
            canvas.drawCircle(focusX, focusY, 10f, reticlePaint);
        }
    }

    private void drawOnionBitmapAligned(Canvas canvas, Bitmap bmp, int viewW, int viewH, Paint paint) {
        if (bmp == null || bmp.isRecycled() || viewW <= 0 || viewH <= 0) return;
        int bw = bmp.getWidth();
        int bh = bmp.getHeight();
        if (bw <= 0 || bh <= 0) return;

        float bmpAspect = (float) bw / bh;
        float viewAspect = (float) viewW / viewH;
        Rect src = new Rect(0, 0, bw, bh);
        if (Math.abs(bmpAspect - viewAspect) < 0.03f) {
            canvas.drawBitmap(bmp, src, new Rect(0, 0, viewW, viewH), paint);
        } else {
            // Center-crop uniformly so different-aspect onion skins never stretch/shift vertically
            float scale = Math.max((float) viewW / bw, (float) viewH / bh);
            float drawW = bw * scale;
            float drawH = bh * scale;
            float left = (viewW - drawW) / 2f;
            float top = (viewH - drawH) / 2f;
            canvas.drawBitmap(bmp, src, new RectF(left, top, left + drawW, top + drawH), paint);
        }
    }

    private void initSkins() {
        _onionSkins = new Bitmap[numSkins];
    }

    public int getNumSkins() {
        return numSkins;
    }
}

