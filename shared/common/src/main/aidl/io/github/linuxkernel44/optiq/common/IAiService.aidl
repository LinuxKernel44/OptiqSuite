package io.github.linuxkernel44.optiq.common;

import io.github.linuxkernel44.optiq.common.IAiListener;

/** The suite's on-device AI, hosted by OptiqEditor. One request runs at a time. */
interface IAiService {
    Bundle status();
    void generate(in Bundle request, IAiListener listener);
    void transcribe(in byte[] pcm, IAiListener listener);
    void cancel(IAiListener listener);
}
