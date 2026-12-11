package robin.stopmotion;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.util.Log;
import android.view.View;
import android.widget.SeekBar;

import java.io.File;
import java.io.FilenameFilter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Created by potterr on 28/07/2016.
 */
public class SquashedPreview extends View {

    private File directory;
    private static String LOGTAG = "StopmotionCameraLog-SquashedPreview";
    Bitmap[] previewImages;

    private String[] thumbnailImages;
    private String[] mainImages;
    private int startOffset = 0;
    private int currentImage = 0;
    private SeekBar seekbar;
    private String main;
    private String thumb;
    private final Set<Integer> selectedIndices = new TreeSet<>();

    public SquashedPreview(Context context) {
        super(context);
    }

    public SquashedPreview(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public SquashedPreview(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public void setSeekbar(SeekBar s) {
        seekbar = s;
    }

    public int getImageNumber() {
        return currentImage;
    }

    public void toggleSelected(int previewIndex) {
        if (previewImages == null || previewIndex < 0 || previewIndex >= previewImages.length) {
            return;
        }
        if (selectedIndices.contains(previewIndex)) {
            selectedIndices.remove(previewIndex);
        } else {
            selectedIndices.add(previewIndex);
        }
        invalidate();
    }

    public boolean isSelected(int previewIndex) {
        return selectedIndices.contains(previewIndex);
    }

    public boolean isCurrentSelected() {
        return selectedIndices.contains(currentImage);
    }

    public int getSelectedCount() {
        return selectedIndices.size();
    }

    public void clearSelection() {
        selectedIndices.clear();
        invalidate();
    }

    public File getMainFileAt(int previewIndex) {
        if (mainImages == null || previewImages == null) return null;
        int actualIndex = startOffset + previewIndex;
        if (actualIndex < 0 || actualIndex >= mainImages.length) return null;
        return new File(mainImages[actualIndex]);
    }

    public File getCurrentMainFile() {
        return getMainFileAt(currentImage);
    }

    public List<File> getSelectedMainFiles() {
        List<File> result = new ArrayList<>();
        for (Integer idx : selectedIndices) {
            File f = getMainFileAt(idx);
            if (f != null && f.exists()) {
                result.add(f);
            }
        }
        return result;
    }

    public List<File> getAllDisplayedMainFiles() {
        List<File> result = new ArrayList<>();
        if (previewImages == null) return result;
        for (int i = 0; i < previewImages.length; i++) {
            File f = getMainFileAt(i);
            if (f != null && f.exists()) {
                result.add(f);
            }
        }
        return result;
    }

    public List<Integer> getSelectedIndices() {
        return new ArrayList<>(selectedIndices);
    }

    public String deleteImage(int imnum, boolean callRenumber) {
        if (mainImages == null) return "Error";
        int actualIndex = callRenumber ? (startOffset + imnum) : imnum;
        if (actualIndex < 0 || actualIndex >= mainImages.length) {
            return "Error";
        }
        String me = mainImages[actualIndex];
        File meFile = new File(me);
        boolean medone = meFile.exists() ? meFile.delete() : true;

        boolean thdone = true;
        if (thumbnailImages != null && actualIndex >= 0 && actualIndex < thumbnailImages.length) {
            File thFile = new File(thumbnailImages[actualIndex]);
            if (thFile.exists()) {
                thdone = thFile.delete();
            }
        } else {
            String base = meFile.getName().endsWith(".jpg") ? meFile.getName().substring(0, meFile.getName().length() - 4) : meFile.getName();
            File thumbDir = new File(meFile.getParent(), StopmotionCamera.THUMBNAIL_SUBFOLDER);
            File altThumb = new File(thumbDir, base + ".thumb.jpg");
            if (altThumb.exists()) {
                thdone = altThumb.delete();
            }
        }

        Log.i(StopmotionCamera.LOGTAG, "del " + me + " medone=" + medone + " thdone=" + thdone);
        if (medone) {
            if (callRenumber) renumber();
            return me;
        } else {
            return "Error";
        }
    }

    private void renumber() {
        java.util.Map<String, Integer> prefixCounters = new java.util.HashMap<>();
        int legacyNum = 0;
        for (int imnum = 0; imnum < mainImages.length; imnum++) {
            File me = new File(mainImages[imnum]);
            if (me.exists()) {
                String oldBase = me.getName().endsWith(".jpg")
                        ? me.getName().substring(0, me.getName().length() - 4)
                        : me.getName();
                String stamp;
                int lastUnderscore = oldBase.lastIndexOf('_');
                if (lastUnderscore >= 0 && lastUnderscore + 1 < oldBase.length()
                        && oldBase.substring(lastUnderscore + 1).matches("\\d+")) {
                    String prefix = oldBase.substring(0, lastUnderscore + 1);
                    Integer cur = prefixCounters.get(prefix);
                    int idx = (cur != null) ? cur : 0;
                    stamp = prefix + String.format(java.util.Locale.US, StopmotionCamera.ORDINAL_NUMBER_FORMAT, idx);
                    prefixCounters.put(prefix, idx + 1);
                } else {
                    stamp = String.format(java.util.Locale.US, StopmotionCamera.IMAGE_NUMBER_FORMAT, legacyNum);
                    legacyNum++;
                }
                if (!stamp.equals(oldBase)) {
                    File newMe = new File(me.getParent(), stamp + ".jpg");
                    me.renameTo(newMe);

                    File thumbDir = new File(me.getParent(), StopmotionCamera.THUMBNAIL_SUBFOLDER);
                    File oldTh = new File(thumbDir, oldBase + ".thumb.jpg");
                    if (oldTh.exists()) {
                        File newTh = new File(thumbDir, stamp + ".thumb.jpg");
                        oldTh.renameTo(newTh);
                    }
                }
            }
        }
        setDirectory();
    }

    public boolean deleteAll() {
        if (mainImages == null) return true;
        boolean ok = true;
        for (int imnum = 0; imnum < mainImages.length; imnum++) {
            if (deleteImage(imnum, false).equals("Error")) ok = false;
        }
        if (directory != null && directory.exists()) {
            File[] remaining = directory.listFiles();
            if (remaining != null) {
                for (File f : remaining) {
                    f.delete();
                }
            }
        }
        selectedIndices.clear();
        setDirectory();
        return ok;
    }

    public void setImageNumber(int i) {
        if (previewImages == null || previewImages.length == 0) return;
        if (i > previewImages.length - 1) i = previewImages.length - 1;
        if (i < 0) i = 0;
        currentImage = i;
        if (seekbar != null) {
            seekbar.setProgress(currentImage);
        }
        invalidate();
    }

    public int getNumberImages() {
        if (previewImages == null) return 0;
        return previewImages.length;
    }

    public void setDirectory() {
        if (this.main == null || this.thumb == null) return;
        setDirectory(this.main, this.thumb);
    }

    public void setDirectory(String main, String thumb) {
        this.thumb = thumb;
        this.main = main;
        selectedIndices.clear();
        currentImage = 0;

        String thumbSub = thumb.startsWith("/") ? thumb.substring(1) : thumb;
        directory = new File(main, thumbSub);

        String[] _thumbnailImages = directory.list(new FilenameFilter() {
            @Override
            public boolean accept(File dir, String filename) {
                return filename.endsWith(".thumb.jpg");
            }
        });
        if (_thumbnailImages == null) _thumbnailImages = new String[0];
        java.util.Arrays.sort(_thumbnailImages);

        String[] _mainImages = (new File(main)).list(new FilenameFilter() {
            @Override
            public boolean accept(File dir, String filename) {
                return filename.endsWith(".jpg");
            }
        });
        if (_mainImages == null) _mainImages = new String[0];
        java.util.Arrays.sort(_mainImages);

        mainImages = new String[_mainImages.length];
        thumbnailImages = new String[_thumbnailImages.length];

        for (int mm = 0; mm < _mainImages.length; mm++) {
            mainImages[mm] = main + "/" + _mainImages[mm];
            Log.d(StopmotionCamera.LOGTAG, "main image now " + mainImages[mm]);
        }
        for (int mm = 0; mm < _thumbnailImages.length; mm++) {
            thumbnailImages[mm] = directory.getPath() + "/" + _thumbnailImages[mm];
            Log.d(StopmotionCamera.LOGTAG, "thumb image now " + thumbnailImages[mm]);
        }

        Log.d(LOGTAG, "images " + thumbnailImages.length);

        if (thumbnailImages.length > 0) {
            int to_be_used = StopmotionCamera.MAX_IMAGES;
            if (thumbnailImages.length < to_be_used) to_be_used = thumbnailImages.length;
            startOffset = thumbnailImages.length - to_be_used;

            previewImages = new Bitmap[to_be_used];
            for (int ii = 0; ii < to_be_used; ii++) {
                int imageindex = ii + startOffset;
                BitmapFactory.Options bmOptions = new BitmapFactory.Options();
                Log.d(LOGTAG, "loading " + thumbnailImages[imageindex]);
                Bitmap pic = BitmapFactory.decodeFile(thumbnailImages[imageindex], bmOptions);
                previewImages[ii] = pic;
            }
            if (seekbar != null) {
                seekbar.setMax(Math.max(0, to_be_used - 1));
                seekbar.setProgress(0);
            }
            currentImage = 0;
        } else {
            startOffset = 0;
            previewImages = null;
            if (seekbar != null) {
                seekbar.setMax(0);
                seekbar.setProgress(0);
            }
        }

        invalidate();
    }

    public void draw(Canvas c) {
        super.draw(c);
        Paint p = new Paint();
        p.setColor(Color.BLACK);
        c.drawRect(new Rect(0, 0, getWidth(), getHeight()), p);

        if (previewImages != null && currentImage >= 0 && currentImage < previewImages.length) {
            int ww = getWidth();
            int wh = getHeight();

            if (previewImages[currentImage] != null && ww > 0 && wh > 0) {
                int w = previewImages[currentImage].getWidth();
                int h = previewImages[currentImage].getHeight();

                if (w > 0 && h > 0) {
                    float r = (float) w / h;
                    int drawW = ww;
                    int drawH = (int) (ww / r);
                    if (drawH > wh) {
                        drawH = wh;
                        drawW = (int) (wh * r);
                    }
                    int left = (ww - drawW) / 2;
                    int top = (wh - drawH) / 2;
                    c.drawBitmap(previewImages[currentImage], new Rect(0, 0, w, h),
                            new Rect(left, top, left + drawW, top + drawH), p);
                }
            }

            boolean isSelected = selectedIndices.contains(currentImage);
            StringBuilder hud = new StringBuilder();
            hud.append("Frame ").append(currentImage + 1).append("/").append(previewImages.length);
            if (isSelected) {
                hud.append("  •  ✓ SELECTED");
            }
            if (!selectedIndices.isEmpty()) {
                hud.append("  (").append(selectedIndices.size()).append(" sel)");
            }

            Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            textPaint.setColor(Color.WHITE);
            textPaint.setTextSize(30f);
            String hudText = hud.toString();
            float tw = textPaint.measureText(hudText);
            float padX = 20f;
            float left = 16f;
            float top = 16f;
            float right = Math.min(ww - 16f, left + tw + padX * 2);
            float bottom = top + 50f;

            Paint bgPill = new Paint(Paint.ANTI_ALIAS_FLAG);
            bgPill.setColor(isSelected ? Color.argb(200, 46, 125, 50) : Color.argb(170, 0, 0, 0));
            c.drawRoundRect(new RectF(left, top, right, bottom), 16f, 16f, bgPill);
            c.drawText(hudText, left + padX, bottom - 15f, textPaint);
        } else {
            p.setColor(Color.WHITE);
            p.setTextSize(32f);
            c.drawText("No frames captured yet", 40, 60, p);
        }
    }
}
