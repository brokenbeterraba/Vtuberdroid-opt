package com.brokenbeterraba.vtuberdroidopt;

import com.brokenbeterraba.vtuberdroidopt.ITouchDebugCallback;

interface ITouchDebugService {
    void startCapture(ITouchDebugCallback callback, int displayRotation) = 1;
    void stopCapture() = 2;
    void destroy() = 16777114;
}
