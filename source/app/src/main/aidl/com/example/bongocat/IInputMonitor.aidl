package com.example.bongocat;

import com.example.bongocat.IInputMonitorCallback;

interface IInputMonitor {
    void destroy() = 16777114;
    void start(IInputMonitorCallback callback);
    void stop();
}