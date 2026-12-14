package com.brokenbeterraba.vtuberdroidopt;

import android.content.Context;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.graphics.ImageFormat;
import android.util.Size;

/** Finds the largest conventional front-camera YUV stream inside the FaceTrack input budget. */
public final class CameraResolutionDetector {
    private CameraResolutionDetector() { }

    /**
     * Returns the highest useful real-time stream at or below 640x480.
     * Face Landmarker input is capped at this size, so selecting a larger source
     * would only increase camera bandwidth and conversion work.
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

            Size bestWithinBudget = null;
            long bestArea = -1L;
            Size smallestConventional = null;
            long smallestConventionalArea = Long.MAX_VALUE;
            Size smallestAny = null;
            long smallestAnyArea = Long.MAX_VALUE;
            for (Size size : outputs) {
                if (size == null || size.getWidth() <= 0 || size.getHeight() <= 0) continue;
                long area = (long) size.getWidth() * size.getHeight();
                if (area < smallestAnyArea) {
                    smallestAnyArea = area;
                    smallestAny = size;
                }
                double ratio = (double) Math.max(size.getWidth(), size.getHeight())
                        / Math.max(1, Math.min(size.getWidth(), size.getHeight()));
                boolean conventional = ratio >= 1.25 && ratio <= 2.0;
                if (!conventional) continue;
                if (area < smallestConventionalArea) {
                    smallestConventionalArea = area;
                    smallestConventional = size;
                }
                if (size.getWidth() <= CameraSizeMath.MAX_WIDTH
                        && size.getHeight() <= CameraSizeMath.MAX_HEIGHT
                        && area > bestArea) {
                    bestArea = area;
                    bestWithinBudget = size;
                }
            }
            if (bestWithinBudget != null) return bestWithinBudget;
            return smallestConventional != null ? smallestConventional : smallestAny;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
