package com.example.bongocat;

interface IInputMonitorCallback {
    void onMouseMove(float x, float y);
    void onMouseButton(boolean down);
    void onKeyEvent(int keyCode, boolean down);
    void onReaderStatus(String status);
}