// Develops a camera RAW file into half-float linear light for the OpenGL renderer.
#include <jni.h>
#include <sys/mman.h>
#include <sys/stat.h>

#include <algorithm>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <memory>
#include <new>
#include <vector>

#include "libraw/libraw.h"

namespace {

// Above this many pixels the sensor is read at half size, to stay within memory and GPU limits.
constexpr uint64_t kFullSizeLimit = 40'000'000;

// A camera lifts the midtones of its own JPEG. This does the same while leaving black and white
// where they are, so nothing is clipped.
constexpr float kMidtoneLift = 1.3f;

// Raw data is usually exposed below the final brightness to protect highlights. The lift is capped
// at one stop, so that night shots and dark frames stay dark instead of turning into noise.
constexpr float kMaxExposureGain = 2.0f;

/** The gain that brings all but the brightest 0.1% of pixels just under white. */
float exposureGain(const uint16_t *pixels, size_t count, int colors) {
    std::vector<size_t> histogram(65536);
    for (size_t i = 0; i < count; i++) {
        uint16_t peak = pixels[i * colors];
        for (int c = 1; c < colors; c++) peak = std::max(peak, pixels[i * colors + c]);
        histogram[peak]++;
    }
    size_t above = 0;
    int level = 65535;
    while (level > 0 && (above += histogram[level]) <= count / 1000) level--;
    return std::clamp(65535.0f / static_cast<float>(std::max(level, 1)), 1.0f, kMaxExposureGain);
}

float baseCurve(float value) {
    return value * (1.0f + kMidtoneLift) / (1.0f + kMidtoneLift * value);
}

uint16_t toHalf(float value) {
    uint32_t bits;
    std::memcpy(&bits, &value, sizeof bits);
    if (bits == 0) return 0;
    const int exponent = static_cast<int>((bits >> 23) & 0xff) - 127 + 15;
    if (exponent <= 0) {
        if (exponent < -10) return 0;
        return static_cast<uint16_t>(((bits & 0x7fffff) | 0x800000) >> (14 - exponent));
    }
    return static_cast<uint16_t>((exponent << 10) | ((bits & 0x7fffff) >> 13));
}

void fail(JNIEnv *env, const char *message) {
    env->ThrowNew(env->FindClass("java/io/IOException"), message);
}

struct Mapping {
    void *data = MAP_FAILED;
    size_t size = 0;
    ~Mapping() {
        if (data != MAP_FAILED) munmap(data, size);
    }
};

struct ImageFree {
    void operator()(libraw_processed_image_t *image) const { LibRaw::dcraw_clear_mem(image); }
};

void setString(JNIEnv *env, jobjectArray array, int index, const char *text) {
    // Makers write plain ASCII. Anything else is dropped, as Java rejects malformed UTF-8 here.
    char ascii[128];
    size_t length = 0;
    for (; text[length] && length < sizeof ascii - 1; length++) {
        const auto c = static_cast<unsigned char>(text[length]);
        ascii[length] = c < 0x80 ? static_cast<char>(c) : '?';
    }
    ascii[length] = 0;
    if (length == 0) return;
    jstring value = env->NewStringUTF(ascii);
    env->SetObjectArrayElement(array, index, value);
    env->DeleteLocalRef(value);
}

// LibRaw does not read the ISO of a DNG that states it beside the picture rather than in an Exif
// block, as Android's own DNG writer does. This picks it up as the file is parsed.
void readIso(void *iso, int tag, int type, int length, unsigned int order, void *stream, INT64) {
    constexpr int kIsoTag = 0x8827, kShortType = 3;
    uint8_t bytes[2];
    if ((tag & 0xffff) != kIsoTag || type != kShortType || length < 1) return;
    if (static_cast<LibRaw_abstract_datastream *>(stream)->read(bytes, 1, 2) != 2) return;
    const bool little = order == 0x4949;
    *static_cast<int *>(iso) = bytes[little ? 0 : 1] | bytes[little ? 1 : 0] << 8;
}

jobject develop(JNIEnv *env, int fd, int maxEdge, jintArray outSize, jobjectArray outNames, jdoubleArray outValues) {
    struct stat info {};
    if (fstat(fd, &info) != 0 || info.st_size <= 0) {
        fail(env, "The file cannot be read");
        return nullptr;
    }
    Mapping file;
    file.size = static_cast<size_t>(info.st_size);
    file.data = mmap(nullptr, file.size, PROT_READ, MAP_PRIVATE, fd, 0);
    if (file.data == MAP_FAILED) {
        fail(env, "The file cannot be mapped");
        return nullptr;
    }

    // The decoder object is far too large for the stack.
    auto raw = std::make_unique<LibRaw>();
    int statedIso = 0;
    raw->set_exifparser_handler(readIso, &statedIso);
    int status = raw->open_buffer(file.data, file.size);
    if (status != LIBRAW_SUCCESS) {
        fail(env, libraw_strerror(status));
        return nullptr;
    }
    const auto &sizes = raw->imgdata.sizes;
    const int longEdge = std::max(sizes.width, sizes.height);

    auto &params = raw->imgdata.params;
    params.output_bps = 16;
    params.output_color = 1;  // sRGB primaries
    params.gamm[0] = 1.0;     // linear: the renderer does the encoding
    params.gamm[1] = 1.0;
    params.use_camera_wb = 1;
    params.highlight = 2;  // blend clipped channels instead of leaving them pink
    params.no_auto_bright = 1;
    params.half_size = longEdge / 2 >= maxEdge ||
                       static_cast<uint64_t>(sizes.width) * sizes.height > kFullSizeLimit;

    if ((status = raw->unpack()) != LIBRAW_SUCCESS || (status = raw->dcraw_process()) != LIBRAW_SUCCESS) {
        fail(env, libraw_strerror(status));
        return nullptr;
    }
    setString(env, outNames, 0, raw->imgdata.idata.make);
    setString(env, outNames, 1, raw->imgdata.idata.model);
    setString(env, outNames, 2, raw->imgdata.lens.Lens);
    const auto &other = raw->imgdata.other;
    const jdouble values[5] = {other.iso_speed > 0 ? other.iso_speed : statedIso, other.shutter, other.aperture, other.focal_len,
                               static_cast<jdouble>(other.timestamp)};
    env->SetDoubleArrayRegion(outValues, 0, 5, values);

    std::unique_ptr<libraw_processed_image_t, ImageFree> image(raw->dcraw_make_mem_image(&status));
    raw->recycle();
    if (!image || image->type != LIBRAW_IMAGE_BITMAP || image->bits != 16 || (image->colors != 1 && image->colors != 3)) {
        fail(env, "This kind of RAW file is not supported");
        return nullptr;
    }

    // Shrinks by a whole factor, averaging, for previews.
    const int longSide = std::max<int>(image->width, image->height);
    const int factor = std::max(1, static_cast<int>((static_cast<int64_t>(longSide) + maxEdge - 1) / maxEdge));
    const int width = image->width / factor;
    const int height = image->height / factor;
    if (width < 1 || height < 1) {
        fail(env, "The picture is empty");
        return nullptr;
    }


    const size_t bytes = static_cast<size_t>(width) * height * 8;
    auto *out = static_cast<uint16_t *>(std::malloc(bytes));
    if (!out) {
        fail(env, "Not enough memory to develop this file");
        return nullptr;
    }
    const auto *pixels = reinterpret_cast<const uint16_t *>(image->data);
    const int colors = image->colors;
    const float gain = exposureGain(pixels, static_cast<size_t>(image->width) * image->height, colors);
    std::vector<uint16_t> table(65536);
    for (int i = 0; i < 65536; i++) {
        table[i] = toHalf(baseCurve(std::min(1.0f, static_cast<float>(i) / 65535.0f * gain)));
    }
    const uint32_t samples = factor * factor;
    for (int y = 0; y < height; y++) {
        for (int x = 0; x < width; x++) {
            uint32_t sum[3] = {0, 0, 0};
            for (int dy = 0; dy < factor; dy++) {
                const size_t row = static_cast<size_t>(y * factor + dy) * image->width;
                for (int dx = 0; dx < factor; dx++) {
                    const uint16_t *p = pixels + (row + x * factor + dx) * colors;
                    for (int c = 0; c < 3; c++) sum[c] += p[colors == 1 ? 0 : c];
                }
            }
            uint16_t *target = out + (static_cast<size_t>(y) * width + x) * 4;
            for (int c = 0; c < 3; c++) target[c] = table[sum[c] / samples];
            target[3] = toHalf(1.0f);
        }
    }

    const jint size[2] = {width, height};
    env->SetIntArrayRegion(outSize, 0, 2, size);
    jobject buffer = env->NewDirectByteBuffer(out, static_cast<jlong>(bytes));
    if (!buffer) std::free(out);
    return buffer;
}

}  // namespace

extern "C" JNIEXPORT jobject JNICALL
Java_io_github_linuxkernel44_optiq_editor_photo_LibRaw_decode(JNIEnv *env, jobject, jint fd, jint maxEdge, jintArray size,
                                                              jobjectArray names, jdoubleArray values) {
    // No C++ exception may cross into Java: a damaged file must only produce an error.
    try {
        return develop(env, fd, maxEdge, size, names, values);
    } catch (const std::bad_alloc &) {
        fail(env, "Not enough memory to develop this file");
    } catch (...) {
        fail(env, "This RAW file could not be decoded");
    }
    return nullptr;
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_linuxkernel44_optiq_editor_photo_LibRaw_free(JNIEnv *env, jobject, jobject buffer) {
    std::free(env->GetDirectBufferAddress(buffer));
}
