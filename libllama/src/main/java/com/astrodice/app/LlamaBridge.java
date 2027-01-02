package com.astrodice.app;

public class LlamaBridge {
    static {
        System.loadLibrary("astrodice-llama");
    }

    public interface ProgressCallback {
        void onProgress(int percent);
    }

    public static native boolean nativeLoadModel(String modelPath);
    public static native String nativeGenerate(String prompt, int maxTokens, float temperature, String[] stopSequences, ProgressCallback callback);
    public static native String nativeApplyChatTemplate(String[] roles, String[] contents, boolean addAssistant);
    public static native void nativeStop();
    public static native void nativeUnload();
}
