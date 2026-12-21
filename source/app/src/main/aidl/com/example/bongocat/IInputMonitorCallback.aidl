package com.example.bongocat;

interface IInputMonitorCallback {
    void onMouseMove(float x, float y);
    void onMouseButton(boolean down);
    void onReaderStatus(String status);
}