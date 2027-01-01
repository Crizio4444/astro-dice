package com.astrodice.app;

public class LlamaBridge {
    static {
        System.loadLibrary("astrodice-llama");
    }

    public static native boolean nativeLoadModel(String modelPath);
    public static native String nativeGenerate(String prompt, int maxTokens, float temperature, String stopSequences);
    public static native void nativeStop();
    public static native void nativeUnload();
}
