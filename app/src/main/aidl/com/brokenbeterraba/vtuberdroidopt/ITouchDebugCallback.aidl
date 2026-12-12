package com.brokenbeterraba.vtuberdroidopt;

oneway interface ITouchDebugCallback {
    void onTouch(float gazeX, float gazeY, boolean fingerDown);
    void onStatus(String state, String detail);
}
