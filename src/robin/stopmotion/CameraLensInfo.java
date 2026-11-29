package robin.stopmotion;

import android.content.Context;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.os.Build;
import android.util.Log;
import android.util.Range;
import android.util.Size;
import android.util.SizeF;
import android.view.SurfaceHolder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class CameraLensInfo {

    private static final String LOGTAG = "StopmotionCameraLog-LensInfo";

    public final String id; // Stable unique identifier stored in SharedPreferences
    public final String openCameraId; // Camera ID passed to CameraManager.openCamera()
    public final String physicalCameraId; // Non-null if targeting a physical camera inside a logical camera
    public final float zoomRatio; // Used when zoom-based switching or fallback is needed
    public final boolean zoomOnlyMode; // True when switching via CONTROL_ZOOM_RATIO on logical camera
    public boolean useZoomFallback = false;

    public final int lensFacing;
    public final int sensorOrientation;
    public final float focalLengthMm;
    public final int eq35mm;
    public final float aperture;
    public final float zoomFactorLabel;
    public final float minimumFocusDistance;
    public final boolean supportsManualFocus;
    public final boolean supportsAutoFocus;
    public final List<Integer> supportedAfModes;
    public final Size[] previewSizes;
    public final Size[] pictureSizes;
    public final Range<Float> zoomRatioRange;
    public final String label;
    public final String shortBadge;

    private CameraLensInfo(
            String id,
            String openCameraId,
            String physicalCameraId,
            float zoomRatio,
            boolean zoomOnlyMode,
            int lensFacing,
            int sensorOrientation,
            float focalLengthMm,
            int eq35mm,
            float aperture,
            float zoomFactorLabel,
            float minimumFocusDistance,
            boolean supportsManualFocus,
            boolean supportsAutoFocus,
            List<Integer> supportedAfModes,
            Size[] previewSizes,
            Size[] pictureSizes,
            Range<Float> zoomRatioRange,
            String label,
            String shortBadge) {
        this.id = id;
        this.openCameraId = openCameraId;
        this.physicalCameraId = physicalCameraId;
        this.zoomRatio = zoomRatio;
        this.zoomOnlyMode = zoomOnlyMode;
        this.lensFacing = lensFacing;
        this.sensorOrientation = sensorOrientation;
        this.focalLengthMm = focalLengthMm;
        this.eq35mm = eq35mm;
        this.aperture = aperture;
        this.zoomFactorLabel = zoomFactorLabel;
        this.minimumFocusDistance = minimumFocusDistance;
        this.supportsManualFocus = supportsManualFocus;
        this.supportsAutoFocus = supportsAutoFocus;
        this.supportedAfModes = supportedAfModes;
        this.previewSizes = previewSizes;
        this.pictureSizes = pictureSizes;
        this.zoomRatioRange = zoomRatioRange;
        this.label = label;
        this.shortBadge = shortBadge;
    }

    public static List<CameraLensInfo> discoverLenses(Context context) {
        List<CameraLensInfo> result = new ArrayList<>();
        CameraManager manager = (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
        if (manager == null) return result;

        Set<String> publicCameraIdSet = new HashSet<>();
        String[] cameraIds;
        try {
            cameraIds = manager.getCameraIdList();
            Collections.addAll(publicCameraIdSet, cameraIds);
        } catch (Exception ex) {
            Log.e(LOGTAG, "Failed to list cameras", ex);
            return result;
        }

        // Track focal signatures we already added for rear/front so we avoid duplicates
        Set<String> seenSignatures = new HashSet<>();

        for (String camId : cameraIds) {
            try {
                CameraCharacteristics chars = manager.getCameraCharacteristics(camId);
                int facing = getInt(chars, CameraCharacteristics.LENS_FACING, CameraCharacteristics.LENS_FACING_BACK);
                float mainFocal = getFirstFloat(chars, CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS, 4.0f);
                int mainEq35 = computeEq35(chars, mainFocal);
                Range<Float> zoomRange = getZoomRange(chars);

                boolean isLogicalMulti = false;
                Set<String> physicalIds = Collections.emptySet();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    int[] caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
                    if (caps != null) {
                        for (int cap : caps) {
                            if (cap == CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA) {
                                isLogicalMulti = true;
                                break;
                            }
                        }
                    }
                    physicalIds = chars.getPhysicalCameraIds();
                }

                if (isLogicalMulti && physicalIds != null && physicalIds.size() > 1) {
                    // Find reference 1x focal length (closest to 24mm eq35, or logical mainFocal)
                    int refEq35 = mainEq35 > 0 ? mainEq35 : 24;

                    // Add physical lenses belonging to this logical camera
                    for (String physId : physicalIds) {
                        try {
                            CameraCharacteristics physChars = manager.getCameraCharacteristics(physId);
                            float pFocal = getFirstFloat(physChars, CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS, mainFocal);
                            int pEq35 = computeEq35(physChars, pFocal);
                            float zoomMult = (refEq35 > 0 && pEq35 > 0) ? ((float) pEq35 / refEq35) : 1.0f;
                            if (pEq35 <= 18 && zoomRange != null && zoomRange.getLower() < 1.0f) {
                                zoomMult = zoomRange.getLower();
                            } else if (pEq35 >= 48) {
                                float approxZoom = Math.max(2.0f, Math.round((pEq35 / 24f) * 2f) / 2f);
                                zoomMult = Math.max(zoomMult, approxZoom);
                            }
                            float clampedZoom = clampZoom(zoomRange, zoomMult);

                            boolean directlyOpenable = publicCameraIdSet.contains(physId);
                            boolean isMainOneX = Math.abs(clampedZoom - 1.0f) < 0.08f;
                            String openId = directlyOpenable ? physId : camId;
                            String targetPhys = (directlyOpenable || isMainOneX) ? null : physId;

                            String sig = facing + ":" + pEq35 + ":" + String.format(Locale.US, "%.1f", pFocal);
                            if (seenSignatures.contains(sig)) {
                                continue;
                            }
                            seenSignatures.add(sig);

                            StreamConfigurationMap physMap = physChars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                            StreamConfigurationMap logMap = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                            Size[] prevSizes = extractPreviewSizes(physMap);
                            Size[] picSizes = extractPictureSizes(physMap);
                            if (prevSizes.length == 0) prevSizes = extractPreviewSizes(logMap);
                            if (picSizes.length == 0) picSizes = extractPictureSizes(logMap);

                            result.add(buildLensInfo(
                                    "cam:" + camId + ":phys:" + physId,
                                    openId,
                                    targetPhys,
                                    clampedZoom,
                                    false,
                                    physChars,
                                    zoomRange,
                                    zoomMult,
                                    prevSizes,
                                    picSizes));
                        } catch (Exception ex) {
                            Log.w(LOGTAG, "Skipping physical camera " + physId, ex);
                        }
                    }

                    // If logical camera supports zoom < 0.85 or > 1.8 and physicalIds didn't expose them separately,
                    // also ensure 0.6x / 3x zoom-switched options exist when hardware zoom supports them.
                    if (facing == CameraCharacteristics.LENS_FACING_BACK && zoomRange != null) {
                        ensureZoomLensIfMissing(result, camId, chars, zoomRange, 0.6f, "0.6x", "Ultra-Wide (0.6x)");
                        ensureZoomLensIfMissing(result, camId, chars, zoomRange, 3.0f, "3x", "Telephoto (3x)");
                    }
                } else {
                    String sig = facing + ":" + mainEq35 + ":" + String.format(Locale.US, "%.1f", mainFocal);
                    if (!seenSignatures.contains(sig)) {
                        seenSignatures.add(sig);
                        StreamConfigurationMap map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                        result.add(buildLensInfo(
                                "cam:" + camId,
                                camId,
                                null,
                                1.0f,
                                false,
                                chars,
                                zoomRange,
                                1.0f,
                                extractPreviewSizes(map),
                                extractPictureSizes(map)));
                    }
                }
            } catch (Exception ex) {
                Log.w(LOGTAG, "Failed inspecting camera " + camId, ex);
            }
        }

        // Sort: Back cameras sorted by zoom/focal length ascending (0.6x, 1x, 3x), then Front cameras
        Collections.sort(result, new Comparator<CameraLensInfo>() {
            @Override
            public int compare(CameraLensInfo a, CameraLensInfo b) {
                int aBack = (a.lensFacing == CameraCharacteristics.LENS_FACING_BACK) ? 0 : 1;
                int bBack = (b.lensFacing == CameraCharacteristics.LENS_FACING_BACK) ? 0 : 1;
                if (aBack != bBack) return Integer.compare(aBack, bBack);
                int eqCmp = Integer.compare(a.eq35mm, b.eq35mm);
                if (eqCmp != 0) return eqCmp;
                return Float.compare(a.zoomFactorLabel, b.zoomFactorLabel);
            }
        });

        for (CameraLensInfo info : result) {
            Log.i(LOGTAG, "Discovered lens: id=" + info.id + " open=" + info.openCameraId
                    + " phys=" + info.physicalCameraId + " zoom=" + info.zoomRatio
                    + " af=" + info.supportsAutoFocus + " mf=" + info.supportsManualFocus
                    + " minFocusDist=" + info.minimumFocusDistance + " label=" + info.label);
        }

        return result;
    }

    private static void ensureZoomLensIfMissing(
            List<CameraLensInfo> list,
            String logicalCamId,
            CameraCharacteristics chars,
            Range<Float> zoomRange,
            float targetZoom,
            String shortBadge,
            String desc) {
        if (targetZoom < zoomRange.getLower() || targetZoom > zoomRange.getUpper()) return;
        for (CameraLensInfo existing : list) {
            if (existing.lensFacing == CameraCharacteristics.LENS_FACING_BACK
                    && Math.abs(existing.zoomFactorLabel - targetZoom) < 0.25f) {
                return;
            }
        }
        float mainFocal = getFirstFloat(chars, CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS, 4.0f);
        int mainEq35 = computeEq35(chars, mainFocal);
        int eq35 = Math.max(10, Math.round(mainEq35 * targetZoom));
        float aperture = getFirstFloat(chars, CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES, 2.0f);
        int orientation = getInt(chars, CameraCharacteristics.SENSOR_ORIENTATION, 90);
        float minFocusDist = getFloat(chars, CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE, 0f);
        List<Integer> afModes = extractAfModes(chars);
        boolean hasAf = hasAnyAf(afModes);
        boolean hasMf = minFocusDist > 0f && afModes.contains(CameraMetadata.CONTROL_AF_MODE_OFF);
        StreamConfigurationMap map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);

        list.add(new CameraLensInfo(
                "cam:" + logicalCamId + ":zoom:" + shortBadge,
                logicalCamId,
                null,
                targetZoom,
                true,
                CameraCharacteristics.LENS_FACING_BACK,
                orientation,
                mainFocal,
                eq35,
                aperture,
                targetZoom,
                minFocusDist,
                hasMf,
                hasAf,
                afModes,
                extractPreviewSizes(map),
                extractPictureSizes(map),
                zoomRange,
                "Rear " + desc + " (~" + eq35 + "mm)",
                shortBadge));
    }

    private static CameraLensInfo buildLensInfo(
            String id,
            String openId,
            String physicalId,
            float zoomRatio,
            boolean zoomOnlyMode,
            CameraCharacteristics chars,
            Range<Float> zoomRange,
            float zoomFactorLabel,
            Size[] prevSizes,
            Size[] picSizes) {
        int facing = getInt(chars, CameraCharacteristics.LENS_FACING, CameraCharacteristics.LENS_FACING_BACK);
        int orientation = getInt(chars, CameraCharacteristics.SENSOR_ORIENTATION, facing == CameraCharacteristics.LENS_FACING_FRONT ? 270 : 90);
        float focal = getFirstFloat(chars, CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS, 4.0f);
        int eq35 = computeEq35(chars, focal);
        float aperture = getFirstFloat(chars, CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES, 1.8f);
        float minFocusDist = getFloat(chars, CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE, 0f);
        List<Integer> afModes = extractAfModes(chars);
        boolean hasAf = hasAnyAf(afModes);
        boolean hasMf = minFocusDist > 0f && afModes.contains(CameraMetadata.CONTROL_AF_MODE_OFF);

        String facingStr = (facing == CameraCharacteristics.LENS_FACING_FRONT) ? "Front" : "Rear";
        String roleStr;
        String badge;
        if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
            roleStr = "Selfie";
            badge = "Front";
        } else if (eq35 <= 18) {
            roleStr = "0.6x Ultra-Wide";
            badge = "0.6x";
        } else if (eq35 >= 48) {
            float approxZoom = Math.max(2.0f, Math.round((eq35 / 24f) * 2f) / 2f);
            String zoomStr = (approxZoom == (int) approxZoom)
                    ? ((int) approxZoom + "x")
                    : String.format(Locale.US, "%.1fx", approxZoom);
            roleStr = zoomStr + " Telephoto";
            badge = zoomStr;
        } else {
            roleStr = "1x Wide";
            badge = "1x";
        }

        String focusHint = hasAf ? "" : " • Fixed Focus";
        String label = String.format(Locale.US, "%s %s (%dmm f/%.1f)%s", facingStr, roleStr, eq35, aperture, focusHint);

        return new CameraLensInfo(
                id,
                openId,
                physicalId,
                zoomRatio,
                zoomOnlyMode,
                facing,
                orientation,
                focal,
                eq35,
                aperture,
                zoomFactorLabel,
                minFocusDist,
                hasMf,
                hasAf,
                afModes,
                prevSizes,
                picSizes,
                zoomRange,
                label,
                badge);
    }

    private static Range<Float> getZoomRange(CameraCharacteristics chars) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                return chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private static float clampZoom(Range<Float> range, float value) {
        if (range == null) return 1.0f;
        return Math.max(range.getLower(), Math.min(range.getUpper(), value));
    }

    private static int computeEq35(CameraCharacteristics chars, float focalMm) {
        SizeF sensorSize = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
        if (sensorSize != null && sensorSize.getWidth() > 0f && focalMm > 0f) {
            return Math.max(10, Math.round((focalMm * 36.0f) / sensorSize.getWidth()));
        }
        return 24;
    }

    private static List<Integer> extractAfModes(CameraCharacteristics chars) {
        List<Integer> list = new ArrayList<>();
        int[] modes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
        if (modes != null) {
            for (int m : modes) {
                list.add(m);
            }
        }
        return list;
    }

    private static boolean hasAnyAf(List<Integer> afModes) {
        return afModes.contains(CameraMetadata.CONTROL_AF_MODE_AUTO)
                || afModes.contains(CameraMetadata.CONTROL_AF_MODE_MACRO)
                || afModes.contains(CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                || afModes.contains(CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO);
    }

    private static Size[] extractPreviewSizes(StreamConfigurationMap map) {
        if (map == null) return new Size[0];
        Size[] sizes = map.getOutputSizes(SurfaceHolder.class);
        if (sizes == null) return new Size[0];
        return sortSizesDescending(sizes);
    }

    private static Size[] extractPictureSizes(StreamConfigurationMap map) {
        if (map == null) return new Size[0];
        Size[] sizes = map.getOutputSizes(ImageFormat.JPEG);
        if (sizes == null) return new Size[0];
        return sortSizesDescending(sizes);
    }

    private static Size[] sortSizesDescending(Size[] input) {
        Size[] copy = input.clone();
        java.util.Arrays.sort(copy, new Comparator<Size>() {
            @Override
            public int compare(Size a, Size b) {
                long areaA = (long) a.getWidth() * a.getHeight();
                long areaB = (long) b.getWidth() * b.getHeight();
                return Long.compare(areaB, areaA);
            }
        });
        return copy;
    }

    private static int getInt(CameraCharacteristics chars, CameraCharacteristics.Key<Integer> key, int def) {
        Integer v = chars.get(key);
        return v != null ? v : def;
    }

    private static float getFloat(CameraCharacteristics chars, CameraCharacteristics.Key<Float> key, float def) {
        Float v = chars.get(key);
        return v != null ? v : def;
    }

    private static float getFirstFloat(CameraCharacteristics chars, CameraCharacteristics.Key<float[]> key, float def) {
        float[] v = chars.get(key);
        return (v != null && v.length > 0) ? v[0] : def;
    }
}
