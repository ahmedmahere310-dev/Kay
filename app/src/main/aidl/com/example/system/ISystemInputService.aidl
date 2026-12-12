package com.example.system;

interface ISystemInputService {
    int getUid() = 1;
    void setScreenSize(float width, float height) = 2;
    void injectMouseMoveTo(float x, float y) = 3;
    void injectMouseMoveBy(float dx, float dy) = 4;
    void injectMouseButton(String button, String action, float x, float y) = 5;
    void injectMouseScroll(float dx, float dy, float x, float y) = 6;
    void injectKey(int action, int keyCode, int metaState) = 7;
    void injectAsciiText(String text) = 8;
    void releaseAll() = 9;
    void destroy() = 16777114;
}
