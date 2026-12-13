#pragma once

#include <cstddef>
#include <cstdint>
#include <cstring>
#include <link.h>
#include <string_view>

namespace zalo_patch {
constexpr std::size_t kMixStart = 0x2e28;
constexpr std::size_t kMixEnd = 0x5630;
constexpr std::uintptr_t kInvalidVaddr = ~std::uintptr_t(0);

using Constructor = void (*)(void*, std::uint32_t, std::int32_t);

struct MaskedInsn {
    std::uint32_t mask;
    std::uint32_t expected;
};

struct GuardInspection {
    int state;
    std::uintptr_t constructorVaddr;
};

constexpr MaskedInsn kFileRecorderCtorPattern[] = {
    {0xffffffffu, 0xa9bd7bfdu},
    {0xffffffffu, 0xf9000bf5u},
    {0xffffffffu, 0x910003fdu},
    {0xffffffffu, 0xa9024ff4u},
    {0x9f00001fu, 0x90000008u},
    {0xffffffffu, 0xaa0003f4u},
    {0xffffffffu, 0x2a0103f5u},
    {0xffc003ffu, 0xf9400108u},
    {0xffffffffu, 0x29010801u},
    {0xffffffffu, 0x91004108u},
    {0xffffffffu, 0xf9000008u},
    {0xffffffffu, 0x2a0103e0u},
    {0xfc000000u, 0x94000000u},
    {0xffffffffu, 0x91006288u},
    {0xffffffffu, 0xf9000a80u},
    {0xffffffffu, 0xaa0803e0u},
    {0xffffffffu, 0x2a1f03e1u},
    {0xffffffffu, 0x5281e702u},
    {0xffffffffu, 0x5285aa09u},
    {0xffffffffu, 0x8b090293u},
    {0xfc000000u, 0x94000000u},
    {0xffffffffu, 0xaa1303e0u},
    {0xffffffffu, 0x2a1503e1u},
    {0xfc000000u, 0x94000000u},
    {0xffffffffu, 0x5285b808u},
    {0xffffffffu, 0x8b080295u},
    {0xffffffffu, 0xaa1503e0u},
    {0xfc000000u, 0x94000000u},
    {0xfc000000u, 0x94000000u},
    {0xffffffffu, 0x528ac708u},
    {0xffffffffu, 0xf92b1a80u},
    {0xffffffffu, 0x8b080288u},
    {0xffffffffu, 0xaa0803e0u},
    {0xfc000000u, 0x94000000u},
    {0xffffffffu, 0xa9424ff4u},
    {0xffffffffu, 0xf9400bf5u},
    {0xffffffffu, 0xa8c37bfdu},
    {0xffffffffu, 0xd65f03c0u},
};

constexpr MaskedInsn kCreateFileRecorderPattern[] = {
    {0xffffffffu, 0xa9bd7bfdu},
    {0xffffffffu, 0xf9000bf5u},
    {0xffffffffu, 0x910003fdu},
    {0xffffffffu, 0xa9024ff4u},
    {0xffffffffu, 0x2a0003f5u},
    {0xffffffffu, 0x528ad400u},
    {0xffffffffu, 0x2a0103f4u},
    {0xfc000000u, 0x94000000u},
    {0xffffffffu, 0xaa0003f3u},
    {0xffffffffu, 0x2a1503e1u},
    {0xffffffffu, 0x2a1403e2u},
    {0xfc000000u, 0x94000000u},
    {0xffffffffu, 0xaa1303e0u},
    {0xffffffffu, 0xf9400bf5u},
    {0xffffffffu, 0xa9424ff4u},
    {0xffffffffu, 0xa8c37bfdu},
    {0xffffffffu, 0xd65f03c0u},
};

constexpr MaskedInsn kResamplerCtorPattern[] = {
    {0xffffffffu, 0x6f00e400u},
    {0xffffffffu, 0xf900301fu},
    {0xffffffffu, 0xad020000u},
    {0xffffffffu, 0xad010000u},
    {0xffffffffu, 0xad000000u},
    {0xffffffffu, 0xd65f03c0u},
};

inline void constructRecorder(Constructor original, void* recorder,
                              std::uint32_t id, std::int32_t format) {
    original(recorder, id, format);
    std::memset(static_cast<char*>(recorder) + kMixStart, 0, kMixEnd - kMixStart);
}

inline bool matchesPattern(const unsigned char* code,
                           const MaskedInsn* pattern, std::size_t count) {
    if (code == nullptr) return false;
    for (std::size_t i = 0; i < count; ++i) {
        std::uint32_t insn = 0;
        std::memcpy(&insn, code + i * sizeof(insn), sizeof(insn));
        if ((insn & pattern[i].mask) != pattern[i].expected) return false;
    }
    return true;
}

inline const unsigned char* resolveSegmentRange(
        const dl_phdr_info* image, std::uintptr_t vaddr, std::size_t size,
        ElfW(Word) requiredFlags = PF_R) {
    if (image == nullptr || image->dlpi_phdr == nullptr || size == 0) return nullptr;
    for (std::size_t i = 0; i < image->dlpi_phnum; ++i) {
        const auto& seg = image->dlpi_phdr[i];
        if (seg.p_type != PT_LOAD) continue;
        if ((seg.p_flags & requiredFlags) != requiredFlags) continue;
        if (seg.p_filesz > seg.p_memsz) continue;
        if (vaddr < seg.p_vaddr) continue;
        const std::uintptr_t rel = vaddr - seg.p_vaddr;
        if (rel > seg.p_filesz || size > seg.p_filesz - rel) continue;
        return reinterpret_cast<const unsigned char*>(image->dlpi_addr + vaddr);
    }
    return nullptr;
}

inline std::uintptr_t resolveDynamicVaddr(
        const dl_phdr_info* image, ElfW(Addr) raw, std::size_t minBytes) {
    if (resolveSegmentRange(image, raw, minBytes, PF_R) != nullptr) return raw;
    if (image->dlpi_addr != 0 && raw >= image->dlpi_addr) {
        const std::uintptr_t vaddr = raw - image->dlpi_addr;
        if (resolveSegmentRange(image, vaddr, minBytes, PF_R) != nullptr) return vaddr;
    }
    return kInvalidVaddr;
}

inline bool readUint32(const dl_phdr_info* image, std::uintptr_t vaddr, std::uint32_t& out) {
    const auto* ptr = resolveSegmentRange(image, vaddr, sizeof(out), PF_R);
    if (ptr == nullptr) return false;
    std::memcpy(&out, ptr, sizeof(out));
    return true;
}

inline bool matchDynamicFuncSymbol(
        const dl_phdr_info* image, std::uintptr_t symtabVaddr, std::uint32_t symIndex,
        const char* strtab, std::size_t strsz, std::string_view name, std::uintptr_t& outVaddr) {
    const std::size_t symIndexSize = static_cast<std::size_t>(symIndex);
    const std::size_t maxSymbols = (~std::size_t(0)) / sizeof(ElfW(Sym));
    if (symIndexSize >= maxSymbols) return false;
    const std::size_t symOffset = symIndexSize * sizeof(ElfW(Sym));
    if (symtabVaddr > (~std::uintptr_t(0)) - symOffset) return false;
    const auto* symPtr = resolveSegmentRange(image, symtabVaddr + symOffset, sizeof(ElfW(Sym)), PF_R);
    if (symPtr == nullptr) return false;
    ElfW(Sym) sym{};
    std::memcpy(&sym, symPtr, sizeof(sym));
    if (sym.st_shndx == SHN_UNDEF || (sym.st_info & 0xfu) != STT_FUNC || sym.st_value == 0) {
        return false;
    }
    if (sym.st_name >= strsz) return false;
    const std::size_t maxLen = strsz - sym.st_name;
    const char* candidate = strtab + sym.st_name;
    const std::size_t len = ::strnlen(candidate, maxLen);
    if (len >= maxLen) return false;
    if (std::string_view(candidate, len) != name) return false;
    outVaddr = sym.st_value;
    return true;
}

inline std::uint32_t elfSysvHash(std::string_view name) {
    std::uint32_t hash = 0;
    for (unsigned char ch : name) {
        hash = (hash << 4) + ch;
        const std::uint32_t hi = hash & 0xf0000000u;
        if (hi != 0) hash ^= hi >> 24;
        hash &= ~hi;
    }
    return hash;
}

inline std::uint32_t elfGnuHash(std::string_view name) {
    std::uint32_t hash = 5381u;
    for (unsigned char ch : name) hash = hash * 33u + ch;
    return hash;
}

inline bool findDynamicSymbol(const dl_phdr_info* image, std::string_view name,
                              std::uintptr_t& outVaddr) {
    if (image == nullptr || image->dlpi_phdr == nullptr) return false;
    const unsigned char* dynBytes = nullptr;
    std::size_t dynCount = 0;
    for (std::size_t i = 0; i < image->dlpi_phnum; ++i) {
        const auto& seg = image->dlpi_phdr[i];
        if (seg.p_type != PT_DYNAMIC) continue;
        if (seg.p_memsz < sizeof(ElfW(Dyn))) return false;
        dynBytes = resolveSegmentRange(image, seg.p_vaddr, seg.p_memsz, PF_R);
        if (dynBytes == nullptr) return false;
        dynCount = seg.p_memsz / sizeof(ElfW(Dyn));
        break;
    }
    if (dynBytes == nullptr) return false;

    bool hasSymtab = false;
    bool hasStrtab = false;
    bool hasHash = false;
    bool hasGnuHash = false;
    ElfW(Addr) symtabRaw = 0;
    ElfW(Addr) strtabRaw = 0;
    ElfW(Addr) hashRaw = 0;
    ElfW(Addr) gnuHashRaw = 0;
    std::size_t strsz = 0;
    std::size_t syment = 0;

    for (std::size_t i = 0; i < dynCount; ++i) {
        ElfW(Dyn) entry{};
        std::memcpy(&entry, dynBytes + i * sizeof(entry), sizeof(entry));
        if (entry.d_tag == DT_NULL) break;
        switch (entry.d_tag) {
            case DT_SYMTAB: symtabRaw = entry.d_un.d_ptr; hasSymtab = true; break;
            case DT_STRTAB: strtabRaw = entry.d_un.d_ptr; hasStrtab = true; break;
            case DT_STRSZ: strsz = entry.d_un.d_val; break;
            case DT_SYMENT: syment = entry.d_un.d_val; break;
            case DT_HASH: hashRaw = entry.d_un.d_ptr; hasHash = true; break;
            case DT_GNU_HASH: gnuHashRaw = entry.d_un.d_ptr; hasGnuHash = true; break;
            default: break;
        }
    }

    if (!hasSymtab || !hasStrtab || strsz == 0 || syment != sizeof(ElfW(Sym))) return false;
    const std::uintptr_t symtabVaddr = resolveDynamicVaddr(image, symtabRaw, sizeof(ElfW(Sym)));
    const std::uintptr_t strtabVaddr = resolveDynamicVaddr(image, strtabRaw, strsz);
    if (symtabVaddr == kInvalidVaddr || strtabVaddr == kInvalidVaddr) return false;
    const auto* strtab = reinterpret_cast<const char*>(
            resolveSegmentRange(image, strtabVaddr, strsz, PF_R));
    if (strtab == nullptr) return false;

    if (hasHash) {
        const std::uintptr_t hashVaddr = resolveDynamicVaddr(image, hashRaw, 2 * sizeof(std::uint32_t));
        if (hashVaddr != kInvalidVaddr) {
            std::uint32_t nbucket = 0;
            std::uint32_t nchain = 0;
            if (readUint32(image, hashVaddr, nbucket)
                    && readUint32(image, hashVaddr + sizeof(std::uint32_t), nchain)
                    && nbucket > 0 && nchain > 0) {
                const std::size_t totalWords = 2 + static_cast<std::size_t>(nbucket)
                        + static_cast<std::size_t>(nchain);
                if (totalWords > nbucket && totalWords <= (~std::size_t(0)) / sizeof(std::uint32_t)
                        && resolveSegmentRange(image, hashVaddr, totalWords * sizeof(std::uint32_t), PF_R) != nullptr) {
                    const std::uintptr_t bucketsVaddr = hashVaddr + 2 * sizeof(std::uint32_t);
                    const std::uintptr_t chainsVaddr = bucketsVaddr
                            + static_cast<std::size_t>(nbucket) * sizeof(std::uint32_t);
                    std::uint32_t idx = 0;
                    const std::uint32_t bucket = elfSysvHash(name) % nbucket;
                    if (readUint32(image, bucketsVaddr + static_cast<std::size_t>(bucket) * sizeof(std::uint32_t), idx)) {
                        for (std::uint32_t steps = 0; idx != 0 && idx < nchain && steps < nchain; ++steps) {
                            if (matchDynamicFuncSymbol(image, symtabVaddr, idx, strtab, strsz, name, outVaddr)) {
                                return true;
                            }
                            if (!readUint32(image, chainsVaddr + static_cast<std::size_t>(idx) * sizeof(std::uint32_t), idx)) {
                                break;
                            }
                        }
                    }
                    return false;
                }
            }
        }
    }

    if (hasGnuHash) {
        const std::uintptr_t gnuVaddr = resolveDynamicVaddr(image, gnuHashRaw, 4 * sizeof(std::uint32_t));
        if (gnuVaddr == kInvalidVaddr) return false;
        std::uint32_t nbuckets = 0;
        std::uint32_t symoffset = 0;
        std::uint32_t bloomSize = 0;
        std::uint32_t bloomShift = 0;
        if (!readUint32(image, gnuVaddr, nbuckets)
                || !readUint32(image, gnuVaddr + 4, symoffset)
                || !readUint32(image, gnuVaddr + 8, bloomSize)
                || !readUint32(image, gnuVaddr + 12, bloomShift)) {
            return false;
        }
        constexpr std::size_t kWordBits = sizeof(ElfW(Addr)) * 8;
        if (nbuckets == 0 || bloomSize == 0 || bloomShift >= kWordBits) return false;
        if (static_cast<std::size_t>(bloomSize) > (~std::size_t(0)) / sizeof(ElfW(Addr))) return false;
        if (static_cast<std::size_t>(nbuckets) > (~std::size_t(0)) / sizeof(std::uint32_t)) return false;
        const std::size_t bloomBytes = static_cast<std::size_t>(bloomSize) * sizeof(ElfW(Addr));
        const std::size_t bucketsBytes = static_cast<std::size_t>(nbuckets) * sizeof(std::uint32_t);
        const std::size_t headerBytes = 4 * sizeof(std::uint32_t);
        if (bloomBytes > (~std::size_t(0)) - headerBytes
                || bucketsBytes > (~std::size_t(0)) - headerBytes - bloomBytes) {
            return false;
        }
        if (resolveSegmentRange(image, gnuVaddr, headerBytes + bloomBytes + bucketsBytes, PF_R) == nullptr) {
            return false;
        }
        const std::uint32_t hash = elfGnuHash(name);
        const std::uintptr_t bloomVaddr = gnuVaddr + headerBytes;
        const std::size_t wordIndex = (hash / kWordBits) % bloomSize;
        const auto* bloomPtr = resolveSegmentRange(
                image, bloomVaddr + wordIndex * sizeof(ElfW(Addr)), sizeof(ElfW(Addr)), PF_R);
        if (bloomPtr == nullptr) return false;
        ElfW(Addr) bloomWord = 0;
        std::memcpy(&bloomWord, bloomPtr, sizeof(bloomWord));
        const ElfW(Addr) mask = (ElfW(Addr)(1) << (hash % kWordBits))
                | (ElfW(Addr)(1) << ((hash >> bloomShift) % kWordBits));
        if ((bloomWord & mask) != mask) return false;

        const std::uintptr_t bucketsVaddr = bloomVaddr + bloomBytes;
        const std::uintptr_t chainsVaddr = bucketsVaddr + bucketsBytes;
        std::uint32_t idx = 0;
        if (!readUint32(image, bucketsVaddr + static_cast<std::size_t>(hash % nbuckets) * sizeof(std::uint32_t), idx)
                || idx < symoffset) {
            return false;
        }
        for (std::uint32_t steps = 0; steps < 65536u; ++steps, ++idx) {
            const std::size_t chainOffset = static_cast<std::size_t>(idx - symoffset) * sizeof(std::uint32_t);
            if (chainsVaddr > (~std::uintptr_t(0)) - chainOffset) return false;
            std::uint32_t chainHash = 0;
            if (!readUint32(image, chainsVaddr + chainOffset, chainHash)) return false;
            if ((chainHash | 1u) == (hash | 1u)
                    && matchDynamicFuncSymbol(image, symtabVaddr, idx, strtab, strsz, name, outVaddr)) {
                return true;
            }
            if ((chainHash & 1u) != 0) break;
        }
    }
    return false;
}

inline GuardInspection inspectZrtcArm64(const dl_phdr_info* image) {
    std::uintptr_t ctorC2 = 0;
    std::uintptr_t ctorC1 = 0;
    std::uintptr_t createFn = 0;
    std::uintptr_t resamplerFn = 0;

    if (!findDynamicSymbol(image, "_ZN6webrtc16FileRecorderImplC2EjNS_11FileFormatsE", ctorC2)
            || !findDynamicSymbol(image, "_ZN6webrtc12FileRecorder18CreateFileRecorderEjNS_11FileFormatsE", createFn)
            || !findDynamicSymbol(image, "_ZN6webrtc9ResamplerC1Ev", resamplerFn)) {
        return {-3, 0};
    }
    if (findDynamicSymbol(image, "_ZN6webrtc16FileRecorderImplC1EjNS_11FileFormatsE", ctorC1)
            && ctorC1 != ctorC2) {
        return {-3, 0};
    }

    if ((ctorC2 & 3u) != 0 || (createFn & 3u) != 0 || (resamplerFn & 3u) != 0) {
        return {-4, 0};
    }

    const auto* ctorCode = resolveSegmentRange(
            image, ctorC2, sizeof(kFileRecorderCtorPattern) / sizeof(MaskedInsn) * sizeof(std::uint32_t),
            PF_R | PF_X);
    const auto* createCode = resolveSegmentRange(
            image, createFn, sizeof(kCreateFileRecorderPattern) / sizeof(MaskedInsn) * sizeof(std::uint32_t),
            PF_R | PF_X);
    const auto* resamplerCode = resolveSegmentRange(
            image, resamplerFn, sizeof(kResamplerCtorPattern) / sizeof(MaskedInsn) * sizeof(std::uint32_t),
            PF_R | PF_X);

    if (!matchesPattern(ctorCode, kFileRecorderCtorPattern,
                        sizeof(kFileRecorderCtorPattern) / sizeof(MaskedInsn))
            || !matchesPattern(createCode, kCreateFileRecorderPattern,
                               sizeof(kCreateFileRecorderPattern) / sizeof(MaskedInsn))
            || !matchesPattern(resamplerCode, kResamplerCtorPattern,
                               sizeof(kResamplerCtorPattern) / sizeof(MaskedInsn))) {
        return {-4, 0};
    }
    return {0, ctorC2};
}
}
