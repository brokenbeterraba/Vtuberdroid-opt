package com.brokenbeterraba.vtuberdroidopt;

import com.brokenbeterraba.vtuberdroidopt.ITouchDebugCallback;

interface ITouchDebugService {
    void startCapture(ITouchDebugCallback callback, int displayRotation);
    void stopCapture();
    void destroy() = 16777114;
    void exit() = 1;
}
