// 変換エンジン (third_party/shunti-kkc) を PC で試すための小さな CLI。端末やエミュレータなしで変換結果と時間を見る。
//   kkc_cli <kkc_lex.bin> <kkc_model.bin> <読み> [左の文脈]
// Windows (MinGW) では wmain で UTF-16 の引数をそのままエンジンに渡す。ビルドは tools/engine-cli/build.ps1
#include <chrono>
#include <cstdio>
#include <cstdint>
#include <string>
#include <vector>

#include "engine.h"

#ifdef _WIN32
#include <windows.h>
#endif

namespace {
std::string utf8(const uint16_t* s, size_t n) {
#ifdef _WIN32
    int len = WideCharToMultiByte(CP_UTF8, 0, reinterpret_cast<const wchar_t*>(s), int(n), nullptr, 0, nullptr, nullptr);
    std::string out(size_t(len), '\0');
    WideCharToMultiByte(CP_UTF8, 0, reinterpret_cast<const wchar_t*>(s), int(n), out.data(), len, nullptr, nullptr);
    return out;
#else
    (void)s;
    (void)n;
    return "?";
#endif
}

std::string narrow(const wchar_t* s) {
    std::wstring w(s);
    return utf8(reinterpret_cast<const uint16_t*>(w.data()), w.size());
}

double ms_since(std::chrono::steady_clock::time_point t0) {
    return std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
}
}  // namespace

int wmain(int argc, wchar_t** argv) {
#ifdef _WIN32
    SetConsoleOutputCP(CP_UTF8);
#endif
    if (argc < 4) {
        std::fprintf(stderr, "usage: kkc_cli <kkc_lex.bin> <kkc_model.bin> <kana> [left_context]\n");
        return 2;
    }
    const std::string lex = narrow(argv[1]);
    const std::string model = narrow(argv[2]);
    const std::wstring kana = argv[3];
    const std::wstring ctx = argc >= 5 ? argv[4] : L"";

    auto t0 = std::chrono::steady_clock::now();
    kkc_engine* e = kkc_open_files(lex.c_str(), model.c_str());
    if (!e) {
        std::fprintf(stderr, "kkc_open_files failed\n");
        return 1;
    }
    std::printf("open: %.0f ms (right context: %s)\n", ms_since(t0), kkc_has_right_ctx(e) ? "yes" : "no");

    std::vector<uint16_t> out(1 << 15);
    const char* modes[] = {"dictionary only", "model", "staged"};
    for (int mode = 0; mode <= 2; mode++) {
        // 2 回目の時間も見る (初回は辞書やキャッシュの温まりを含む)
        int n = 0;
        double first = 0, second = 0;
        for (int rep = 0; rep < 2; rep++) {
            auto t1 = std::chrono::steady_clock::now();
            n = kkc_convert(e, reinterpret_cast<const uint16_t*>(ctx.data()), int(ctx.size()),
                            reinterpret_cast<const uint16_t*>(kana.data()), int(kana.size()), 5, mode, out.data(), int(out.size()));
            (rep == 0 ? first : second) = ms_since(t1);
        }
        std::printf("\n[%s] %d candidates, %.1f ms (2nd: %.1f ms)\n", modes[mode], n, first, second);
        size_t st = 0;
        for (int i = 0; i < n; i++) {
            size_t en = st;
            while (out[en]) en++;
            std::printf("  %d. %s\n", i + 1, utf8(out.data() + st, en - st).c_str());
            st = en + 1;
        }
        if (mode == 1) {
            int32_t ends[256], lens[256];
            int ns = kkc_last_segments(e, ends, lens, 256);
            std::printf("  segments:");
            for (int i = 0; i < ns; i++) std::printf(" %d/%d", ends[i], lens[i]);
            std::printf("\n");
        }
    }

    std::vector<uint16_t> comp(1 << 12);
    const std::wstring prefix = kana.substr(0, 2);
    int nc = kkc_complete(e, reinterpret_cast<const uint16_t*>(prefix.data()), int(prefix.size()), 6, 5, comp.data(), int(comp.size()));
    std::printf("\ncomplete(%s):", narrow(prefix.c_str()).c_str());
    size_t st = 0;
    for (int i = 0; i < nc; i++) {
        size_t en = st;
        while (comp[en]) en++;
        std::printf(" %s", utf8(comp.data() + st, en - st).c_str());
        st = en + 1;
    }
    std::printf("\n");
    kkc_close(e);
    return 0;
}
