#include "recorder_guard.h"
#include <array>
#include <cassert>
#include <cstring>
#include <string>
#include <vector>

namespace {
int calls;
void hostConstructor(void* object, std::uint32_t id, std::int32_t format) {
    assert(id == 7 && format == 1);
    ++calls;
    std::memset(object, 0x11, 0x40);
    std::uint64_t lock = 0x123456789abcdef0;
    std::memcpy(static_cast<char*>(object) + 0x5630, &lock, sizeof(lock));
}

constexpr std::uint32_t kCtorInsns[] = {
    0xa9bd7bfdu, 0xf9000bf5u, 0x910003fdu, 0xa9024ff4u,
    0x900009c8u, 0xaa0003f4u, 0x2a0103f5u, 0xf9477108u,
    0x29010801u, 0x91004108u, 0xf9000008u, 0x2a0103e0u,
    0x94043134u, 0x91006288u, 0xf9000a80u, 0xaa0803e0u,
    0x2a1f03e1u, 0x5281e702u, 0x5285aa09u, 0x8b090293u,
    0x9403c130u, 0xaa1303e0u, 0x2a1503e1u, 0x94043121u,
    0x5285b808u, 0x8b080295u, 0xaa1503e0u, 0x94040e79u,
    0x9403defcu, 0x528ac708u, 0xf92b1a80u, 0x8b080288u,
    0xaa0803e0u, 0x94040e73u, 0xa9424ff4u, 0xf9400bf5u,
    0xa8c37bfdu, 0xd65f03c0u,
};

constexpr std::uint32_t kCreateInsns[] = {
    0xa9bd7bfdu, 0xf9000bf5u, 0x910003fdu, 0xa9024ff4u,
    0x2a0003f5u, 0x528ad400u, 0x2a0103f4u, 0x9403c134u,
    0xaa0003f3u, 0x2a1503e1u, 0x2a1403e2u, 0x94043160u,
    0xaa1303e0u, 0xf9400bf5u, 0xa9424ff4u, 0xa8c37bfdu,
    0xd65f03c0u,
};

constexpr std::uint32_t kResamplerInsns[] = {
    0x6f00e400u, 0xf900301fu, 0xad020000u, 0xad010000u,
    0xad000000u, 0xd65f03c0u,
};

struct SyntheticImage {
    std::vector<unsigned char> memory;
    std::vector<ElfW(Phdr)> phdrs;
    dl_phdr_info info{};
    std::uintptr_t ctorVaddr = 0x2000;
    std::uintptr_t createVaddr = 0x2100;
    std::uintptr_t resamplerVaddr = 0x2200;
    std::uintptr_t hashVaddr = 0;

    static SyntheticImage build(bool includeSysvHash, bool includeGnuHash, bool relocateDynPtrs,
                                bool includeC1 = true, std::uintptr_t c1OffsetDelta = 0,
                                ElfW(Word) textFlags = PF_R | PF_X,
                                std::uintptr_t ctorShift = 0,
                                unsigned char ctorSymInfo = ELF64_ST_INFO(STB_GLOBAL, STT_FUNC),
                                std::uint16_t ctorShndx = 1) {
        SyntheticImage img;
        img.memory.assign(0x4000, 0);
        img.ctorVaddr = 0x2000 + ctorShift;

        std::memcpy(img.memory.data() + img.ctorVaddr, kCtorInsns, sizeof(kCtorInsns));
        std::memcpy(img.memory.data() + img.createVaddr, kCreateInsns, sizeof(kCreateInsns));
        std::memcpy(img.memory.data() + img.resamplerVaddr, kResamplerInsns, sizeof(kResamplerInsns));

        struct SymSpec {
            std::string name;
            std::uintptr_t value;
            unsigned char info;
            std::uint16_t shndx;
        };
        std::vector<SymSpec> specs = {
            {"_ZN6webrtc16FileRecorderImplC2EjNS_11FileFormatsE", img.ctorVaddr, ctorSymInfo, ctorShndx},
            {"_ZN6webrtc12FileRecorder18CreateFileRecorderEjNS_11FileFormatsE", img.createVaddr,
             ELF64_ST_INFO(STB_GLOBAL, STT_FUNC), 1},
            {"_ZN6webrtc9ResamplerC1Ev", img.resamplerVaddr,
             ELF64_ST_INFO(STB_GLOBAL, STT_FUNC), 1},
        };
        if (includeC1) {
            specs.push_back({"_ZN6webrtc16FileRecorderImplC1EjNS_11FileFormatsE",
                             img.ctorVaddr + c1OffsetDelta,
                             ELF64_ST_INFO(STB_GLOBAL, STT_FUNC), 1});
        }

        std::string strtab(1, '\0');
        std::vector<ElfW(Sym)> syms(1);
        for (const auto& spec : specs) {
            ElfW(Sym) s{};
            s.st_name = static_cast<ElfW(Word)>(strtab.size());
            s.st_info = spec.info;
            s.st_shndx = spec.shndx;
            s.st_value = spec.value;
            syms.push_back(s);
            strtab.append(spec.name);
            strtab.push_back('\0');
        }

        constexpr std::uintptr_t kSymtabVaddr = 0x100;
        const std::size_t symBytes = syms.size() * sizeof(ElfW(Sym));
        std::memcpy(img.memory.data() + kSymtabVaddr, syms.data(), symBytes);

        constexpr std::uintptr_t kStrtabVaddr = 0x400;
        std::memcpy(img.memory.data() + kStrtabVaddr, strtab.data(), strtab.size());

        std::uintptr_t sysvVaddr = 0x900;
        img.hashVaddr = sysvVaddr;
        if (includeSysvHash) {
            constexpr std::uint32_t kBuckets = 8;
            const std::uint32_t nchain = static_cast<std::uint32_t>(syms.size());
            std::vector<std::uint32_t> table(2 + kBuckets + nchain, 0);
            table[0] = kBuckets;
            table[1] = nchain;
            for (std::uint32_t idx = 1; idx < nchain; ++idx) {
                const std::uint32_t b = zalo_patch::elfSysvHash(specs[idx - 1].name) % kBuckets;
                table[2 + kBuckets + idx] = table[2 + b];
                table[2 + b] = idx;
            }
            std::memcpy(img.memory.data() + sysvVaddr, table.data(),
                        table.size() * sizeof(std::uint32_t));
        }

        std::uintptr_t gnuVaddr = 0xb00;
        if (includeGnuHash) {
            constexpr std::uint32_t kBuckets = 1;
            constexpr std::uint32_t kSymOffset = 1;
            constexpr std::uint32_t kBloomSize = 1;
            constexpr std::uint32_t kBloomShift = 6;
            constexpr std::size_t kWordBits = sizeof(ElfW(Addr)) * 8;
            ElfW(Addr) bloom = 0;
            std::vector<std::uint32_t> chains;
            for (std::size_t i = 0; i < specs.size(); ++i) {
                const std::uint32_t h = zalo_patch::elfGnuHash(specs[i].name);
                bloom |= (ElfW(Addr)(1) << (h % kWordBits))
                        | (ElfW(Addr)(1) << ((h >> kBloomShift) % kWordBits));
                std::uint32_t entry = h & ~1u;
                if (i + 1 == specs.size()) entry |= 1u;
                chains.push_back(entry);
            }
            std::size_t pos = gnuVaddr;
            auto put32 = [&](std::uint32_t v) {
                std::memcpy(img.memory.data() + pos, &v, sizeof(v));
                pos += sizeof(v);
            };
            put32(kBuckets);
            put32(kSymOffset);
            put32(kBloomSize);
            put32(kBloomShift);
            std::memcpy(img.memory.data() + pos, &bloom, sizeof(bloom));
            pos += sizeof(bloom);
            put32(kSymOffset);
            std::memcpy(img.memory.data() + pos, chains.data(), chains.size() * sizeof(std::uint32_t));
        }

        const auto base = reinterpret_cast<std::uintptr_t>(img.memory.data());
        auto dynPtr = [&](std::uintptr_t vaddr) -> ElfW(Addr) {
            return relocateDynPtrs ? static_cast<ElfW(Addr)>(base + vaddr)
                                   : static_cast<ElfW(Addr)>(vaddr);
        };

        std::vector<ElfW(Dyn)> dyns;
        auto pushDyn = [&](ElfW(Sxword) tag, ElfW(Addr) val) {
            ElfW(Dyn) d{};
            d.d_tag = tag;
            d.d_un.d_ptr = val;
            dyns.push_back(d);
        };
        pushDyn(DT_SYMTAB, dynPtr(kSymtabVaddr));
        pushDyn(DT_STRTAB, dynPtr(kStrtabVaddr));
        pushDyn(DT_STRSZ, strtab.size());
        pushDyn(DT_SYMENT, sizeof(ElfW(Sym)));
        if (includeSysvHash) pushDyn(DT_HASH, dynPtr(sysvVaddr));
        if (includeGnuHash) pushDyn(DT_GNU_HASH, dynPtr(gnuVaddr));
        pushDyn(DT_NULL, 0);

        constexpr std::uintptr_t kDynVaddr = 0x3000;
        std::memcpy(img.memory.data() + kDynVaddr, dyns.data(), dyns.size() * sizeof(ElfW(Dyn)));

        ElfW(Phdr) roLoad{};
        roLoad.p_type = PT_LOAD;
        roLoad.p_flags = PF_R;
        roLoad.p_vaddr = 0;
        roLoad.p_filesz = 0x2000;
        roLoad.p_memsz = 0x2000;

        ElfW(Phdr) textLoad{};
        textLoad.p_type = PT_LOAD;
        textLoad.p_flags = textFlags;
        textLoad.p_vaddr = 0x2000;
        textLoad.p_filesz = 0x1000;
        textLoad.p_memsz = 0x1000;

        ElfW(Phdr) rwLoad{};
        rwLoad.p_type = PT_LOAD;
        rwLoad.p_flags = PF_R | PF_W;
        rwLoad.p_vaddr = 0x3000;
        rwLoad.p_filesz = 0x1000;
        rwLoad.p_memsz = 0x1000;

        ElfW(Phdr) dynPhdr{};
        dynPhdr.p_type = PT_DYNAMIC;
        dynPhdr.p_flags = PF_R | PF_W;
        dynPhdr.p_vaddr = kDynVaddr;
        dynPhdr.p_filesz = dyns.size() * sizeof(ElfW(Dyn));
        dynPhdr.p_memsz = dyns.size() * sizeof(ElfW(Dyn));

        img.phdrs = {roLoad, textLoad, rwLoad, dynPhdr};
        img.info.dlpi_addr = base;
        img.info.dlpi_name = "/data/app/com.zing.zalo/split_config.arm64_v8a.apk!/lib/arm64-v8a/libzrtc.so";
        img.info.dlpi_phdr = img.phdrs.data();
        img.info.dlpi_phnum = static_cast<ElfW(Half)>(img.phdrs.size());
        return img;
    }

    void patchInsn(std::uintptr_t vaddr, std::size_t index, std::uint32_t value) {
        std::memcpy(memory.data() + vaddr + index * sizeof(value), &value, sizeof(value));
    }
};

void testConstructRecorder() {
    std::array<unsigned char, 0x56a0> recorder;
    recorder.fill(0xa5);
    zalo_patch::constructRecorder(hostConstructor, recorder.data(), 7, 1);
    assert(calls == 1);
    std::int32_t in = 0;
    std::int32_t out = 0;
    std::memcpy(&in, recorder.data() + 0x5628, sizeof(in));
    std::memcpy(&out, recorder.data() + 0x562c, sizeof(out));
    assert(in == 0 && out == 0);
    for (std::size_t i = 0x2e28; i < 0x5628; ++i) assert(recorder[i] == 0);
    std::uint64_t lock = 0;
    std::memcpy(&lock, recorder.data() + 0x5630, sizeof(lock));
    assert(lock == 0x123456789abcdef0);
    assert(recorder[0] == 0x11);
    assert(recorder[0x2e27] == 0xa5);
    assert(recorder[0x5638] == 0xa5);
    assert(recorder.back() == 0xa5);
}

void testDynamicInspectionAccept() {
    auto sysv = SyntheticImage::build(true, false, false);
    auto r1 = zalo_patch::inspectZrtcArm64(&sysv.info);
    assert(r1.state == 0 && r1.constructorVaddr == 0x2000);

    auto relocated = SyntheticImage::build(true, false, true);
    auto r2 = zalo_patch::inspectZrtcArm64(&relocated.info);
    assert(r2.state == 0 && r2.constructorVaddr == 0x2000);

    auto gnuOnly = SyntheticImage::build(false, true, false);
    auto r3 = zalo_patch::inspectZrtcArm64(&gnuOnly.info);
    assert(r3.state == 0 && r3.constructorVaddr == 0x2000);

    auto noC1 = SyntheticImage::build(true, false, false, false);
    auto r4 = zalo_patch::inspectZrtcArm64(&noC1.info);
    assert(r4.state == 0 && r4.constructorVaddr == 0x2000);

    auto badSysvFallback = SyntheticImage::build(true, true, false);
    std::uint32_t zero = 0;
    std::memcpy(badSysvFallback.memory.data() + badSysvFallback.hashVaddr, &zero, sizeof(zero));
    auto r5 = zalo_patch::inspectZrtcArm64(&badSysvFallback.info);
    assert(r5.state == 0 && r5.constructorVaddr == 0x2000);
}

void testDynamicInspectionReject() {
    auto gnuBadShift = SyntheticImage::build(false, true, false);
    std::uint32_t badShift = 64;
    std::memcpy(gnuBadShift.memory.data() + 0xb00 + 12, &badShift, sizeof(badShift));
    assert(zalo_patch::inspectZrtcArm64(&gnuBadShift.info).state == -3);

    auto gnuBloomMiss = SyntheticImage::build(false, true, false);
    ElfW(Addr) emptyBloom = 0;
    std::memcpy(gnuBloomMiss.memory.data() + 0xb00 + 16, &emptyBloom, sizeof(emptyBloom));
    assert(zalo_patch::inspectZrtcArm64(&gnuBloomMiss.info).state == -3);

    auto gnuBucketBelowOffset = SyntheticImage::build(false, true, false);
    std::uint32_t zeroBucket = 0;
    std::memcpy(gnuBucketBelowOffset.memory.data() + 0xb00 + 16 + sizeof(ElfW(Addr)),
                &zeroBucket, sizeof(zeroBucket));
    assert(zalo_patch::inspectZrtcArm64(&gnuBucketBelowOffset.info).state == -3);
    auto c1Mismatch = SyntheticImage::build(true, false, false, true, 0x10);
    assert(zalo_patch::inspectZrtcArm64(&c1Mismatch.info).state == -3);

    auto undefSym = SyntheticImage::build(true, false, false, true, 0, PF_R | PF_X, 0,
                                          ELF64_ST_INFO(STB_GLOBAL, STT_FUNC), SHN_UNDEF);
    assert(zalo_patch::inspectZrtcArm64(&undefSym.info).state == -3);

    auto nonFuncSym = SyntheticImage::build(true, false, false, true, 0, PF_R | PF_X, 0,
                                            ELF64_ST_INFO(STB_GLOBAL, STT_OBJECT), 1);
    assert(zalo_patch::inspectZrtcArm64(&nonFuncSym.info).state == -3);

    auto noHash = SyntheticImage::build(false, false, false);
    assert(zalo_patch::inspectZrtcArm64(&noHash.info).state == -3);

    auto cyclicHash = SyntheticImage::build(true, false, false);
    std::uint32_t selfLoop = 1;
    std::memcpy(cyclicHash.memory.data() + cyclicHash.hashVaddr + (2 + 8 + 1) * sizeof(std::uint32_t),
                &selfLoop, sizeof(selfLoop));
    for (std::uint32_t b = 0; b < 8; ++b) {
        std::memcpy(cyclicHash.memory.data() + cyclicHash.hashVaddr + (2 + b) * sizeof(std::uint32_t),
                    &selfLoop, sizeof(selfLoop));
    }
    assert(zalo_patch::inspectZrtcArm64(&cyclicHash.info).state == -3);

    auto nonExec = SyntheticImage::build(true, false, false, true, 0, PF_R);
    assert(zalo_patch::inspectZrtcArm64(&nonExec.info).state == -4);

    auto unaligned = SyntheticImage::build(true, false, false, true, 0, PF_R | PF_X, 2);
    assert(zalo_patch::inspectZrtcArm64(&unaligned.info).state == -4);

    auto fixedMemset = SyntheticImage::build(true, false, false);
    fixedMemset.patchInsn(fixedMemset.ctorVaddr, 17, 0x528ac302u);
    assert(zalo_patch::inspectZrtcArm64(&fixedMemset.info).state == -4);

    auto movedLock = SyntheticImage::build(true, false, false);
    movedLock.patchInsn(movedLock.ctorVaddr, 30, 0xf92b1e80u);
    assert(zalo_patch::inspectZrtcArm64(&movedLock.info).state == -4);

    auto resizedAlloc = SyntheticImage::build(true, false, false);
    resizedAlloc.patchInsn(resizedAlloc.createVaddr, 5, 0x528ad600u);
    assert(zalo_patch::inspectZrtcArm64(&resizedAlloc.info).state == -4);

    auto changedResampler = SyntheticImage::build(true, false, false);
    changedResampler.patchInsn(changedResampler.resamplerVaddr, 1, 0xf900341fu);
    assert(zalo_patch::inspectZrtcArm64(&changedResampler.info).state == -4);
}
}

int main() {
    testConstructRecorder();
    testDynamicInspectionAccept();
    testDynamicInspectionReject();
}
