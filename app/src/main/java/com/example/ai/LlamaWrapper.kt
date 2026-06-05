// AI/app/src/main/java/com/example/ai/LlamaWrapper.kt
package com.example.ai

import android.util.Log

class LlamaWrapper {

    external fun loadModel(modelPath: String): String
    external fun generate(prompt: String, maxTokens: Int): String
    external fun freeModel()

    companion object {
        private const val TAG = "LlamaWrapper"
        init {
            try {
                System.loadLibrary("ggml-base")
                Log.i(TAG, "libggml-base.so loaded successfully")
            } catch (e: UnsatisfiedLinkError) {
                Log.e(TAG, "Failed to load libggml-base.so: ${e.message}")
            }
            try {
                System.loadLibrary("ggml")
                Log.i(TAG, "libggml.so loaded successfully")
            } catch (e: UnsatisfiedLinkError) {
                Log.e(TAG, "Failed to load libggml.so: ${e.message}")
            }
            try {
                System.loadLibrary("ggml-cpu")
                Log.i(TAG, "libggml-cpu.so loaded successfully")
            } catch (e: UnsatisfiedLinkError) {
                Log.e(TAG, "Failed to load libggml-cpu.so: ${e.message}")
            }
            try {
                System.loadLibrary("llama-common")
                Log.i(TAG, "libllama-common.so loaded successfully")
            } catch (e: UnsatisfiedLinkError) {
                Log.e(TAG, "Failed to load libllama-common.so: ${e.message}")
            }
            try {
                System.loadLibrary("llama")
                Log.i(TAG, "libllama.so loaded successfully")
            } catch (e: UnsatisfiedLinkError) {
                Log.e(TAG, "Failed to load libllama.so: ${e.message}")
            }
            try {
                System.loadLibrary("llama_bridge")
                Log.i(TAG, "libllama_bridge.so loaded successfully")
            } catch (e: UnsatisfiedLinkError) {
                Log.e(TAG, "Failed to load libllama_bridge.so: ${e.message}")
            }
        }
    }
}