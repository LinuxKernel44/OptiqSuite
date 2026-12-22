package io.github.linuxkernel44.optiq.common;

oneway interface IAiListener {
    void onStage(int stage);
    void onResult(String text);
    void onError(String message);
}
