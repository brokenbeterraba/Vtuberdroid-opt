package com.brokenbeterraba.vtuberdroidopt;

import android.content.Context;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.graphics.ImageFormat;
import android.util.Size;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Finds a real-time front-camera YUV stream suitable for automatic setup. */
public final class CameraResolutionDetector {
    private CameraResolutionDetector() { }

    /**
     * Returns the largest conventional real-time YUV video stream exposed by the camera.
     * Returns null when the camera metadata or supported YUV stream cannot be read.
     */
    public static Size detect(Context context) {
        try {
            CameraManager manager = (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
            if (manager == null) return null;
            String selectedId = null;
            for (String id : manager.getCameraIdList()) {
                CameraCharacteristics c = manager.getCameraCharacteristics(id);
                Integer facing = c.get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT) {
                    selectedId = id;
                    break;
                }
            }
            if (selectedId == null) return null;

            CameraCharacteristics characteristics = manager.getCameraCharacteristics(selectedId);
            StreamConfigurationMap map =
                    characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map == null) return null;
            Size[] outputs = map.getOutputSizes(ImageFormat.YUV_420_888);
            if (outputs == null || outputs.length == 0) return null;

            List<Size> candidates = new ArrayList<>();
            for (Size size : outputs) {
                if (size == null || size.getWidth() <= 0 || size.getHeight() <= 0) continue;
                long area = (long) size.getWidth() * size.getHeight();
                double ratio = (double) Math.max(size.getWidth(), size.getHeight())
                        / Math.max(1, Math.min(size.getWidth(), size.getHeight()));
                if (ratio >= 1.25 && ratio <= 2.0) {
                    candidates.add(size);
                }
            }
            if (candidates.isEmpty()) {
                for (Size size : outputs) {
                    if (size != null && size.getWidth() > 0 && size.getHeight() > 0) {
                        candidates.add(size);
                    }
                }
            }
            if (candidates.isEmpty()) return null;

            Collections.sort(candidates, Comparator.comparingLong(
                    size -> (long) size.getWidth() * size.getHeight()));
            return candidates.get(candidates.size() - 1);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
