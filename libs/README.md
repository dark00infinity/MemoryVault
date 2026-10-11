# llama-android-release.aar

On-device LLM engine, built from the upstream llama.cpp Android example
(`examples/llama.android`, package `com.arm.aichat`) at a revision that supports Gemma 4.
ABIs: arm64-v8a (phones) and x86_64 (emulator).

Local patches on top of upstream:

- `ai_chat.cpp`: chat template rendered with `use_jinja = true` (required by Gemma 4's template).
- `common/chat.cpp`: `common_chat_format_single` renders with `enable_thinking = false`, so Gemma 4 answers directly instead of emitting a reasoning channel.
- `InferenceEngineImpl.kt`: `setSystemPrompt` allowed at any time (it resets the native
  conversation, which gives stateless RAG answers); added `stopGeneration()`; generation
  can restart after a stop.
- `InferenceEngineImpl.kt`: native calls are ordinary JNI calls, not `@FastNative`. A fast-native call cannot be paused, so when a garbage collection happened during a long call (reading a long prompt takes tens of seconds on a slow phone) the runtime waited 30 seconds and then aborted the whole app.
- `logging.h`: no `__android_log_is_loggable` (API 30) so the library works on API 29.
- Build settings: NDK 28.2, minSdk 29, CMake 3.31.6, JDK 17, Gradle 8.13.
