import struct, os

# Build a minimal valid ARM32 ELF32 shared library (libtvpatch.so)
# Exports: JNI_OnLoad
# Imports: kill (from libc.so via .plt/.got.plt)

def align(v, a):
    return (v + a - 1) & ~(a - 1)

# --- 1. Strings ---
dynstr = b"\x00JNI_OnLoad\x00kill\x00libc.so\x00"
str_Process = b"android/os/Process\x00"
str_sendSignal = b"sendSignal\x00"
str_sig = b"(II)V\x00"

# Fixed layout inside PT_LOAD #0 (RX: 0x0000 .. 0x2000) and PT_LOAD #1 (RW: 0x2000 .. 0x3000)
# Offsets in RX segment:
# 0x0000: Elf32_Ehdr (52 bytes)
# 0x0034: Elf32_Phdr[3] (3 * 32 = 96 bytes -> 0x0094)
# 0x0100: .hash (16 + 12 = 28 bytes)
# 0x0120: .dynsym (3 * 16 = 48 bytes: null, JNI_OnLoad, kill)
# 0x0150: .dynstr
# 0x0180: .rel.plt (1 * 8 = 8 bytes)
# 0x0200: .plt (20 + 12 = 32 bytes)
# 0x0300: .text (hook_sendSignal + JNI_OnLoad + literal strings)
#
# Offsets in RW segment (vaddr 0x2000, file offset 0x1000):
# 0x2000 (file 0x1000): .dynamic
# 0x2100 (file 0x1100): .got.plt (3 * 4 + 1 * 4 = 16 bytes)

OFF_HASH = 0x0100
OFF_DYNSYM = 0x0120
OFF_DYNSTR = 0x0150
OFF_RELPLT = 0x0180
OFF_PLT = 0x0200
OFF_TEXT = 0x0300

VADDR_DYNAMIC = 0x2000
FILE_DYNAMIC = 0x1000
VADDR_GOTPLT = 0x2100
FILE_GOTPLT = 0x1100

# --- 2. Build .text at 0x0300 ---
# hook_sendSignal at 0x0300:
#   CMP R3, #9          -> e3530009
#   BXEQ LR             -> 012fff1e
#   MOV R0, R2          -> e1a00002
#   MOV R1, R3          -> e1a01003
#   B kill_plt (0x0214) -> ea......
hook_off = OFF_TEXT
plt_kill_vaddr = OFF_PLT + 20  # 0x0214
b_pc = hook_off + 16 + 8       # PC = cur + 8
b_imm = ((plt_kill_vaddr - b_pc) >> 2) & 0x00ffffff
hook_code = struct.pack("<IIIII",
    0xe3530009, # cmp r3, #9
    0x012fff1e, # bxeq lr
    0xe1a00002, # mov r0, r2
    0xe1a01003, # mov r1, r3
    0xea000000 | b_imm # b plt_kill
)

# JNI_OnLoad at 0x0320:
jni_off = 0x0320
# Stack frame:
#   PUSH {r4, r5, r6, lr}  (16 bytes)
#   SUB sp, sp, #24        (sp+0 = env, sp+4..sp+15 = JNINativeMethod, sp+16..23 align)
#   ...
#   ADD sp, sp, #24
#   POP {r4, r5, r6, pc}
# Strings placed right after JNI_OnLoad at 0x03c0, 0x03d4, 0x03e0
str_proc_off = 0x03c0
str_send_off = 0x03d4
str_sig_off  = 0x03e0

def arm_adr(rd, cur_off, target_off):
    diff = target_off - (cur_off + 8)
    if diff >= 0:
        assert diff < 256 or (diff & 3 == 0 and diff < 1024)
        if diff < 256:
            return 0xe28f0000 | (rd << 12) | diff
        return 0xe28f0f00 | (rd << 12) | (diff >> 2)
    else:
        adiff = -diff
        assert adiff < 256
        return 0xe24f0000 | (rd << 12) | adiff

insns = []
def emit(word):
    insns.append(word)
def cur():
    return jni_off + len(insns) * 4

emit(0xe92d4070) # push {r4, r5, r6, lr}
emit(0xe24dd018) # sub sp, sp, #24
emit(0xe1a04000) # mov r4, r0 (vm)
emit(0xe5943000) # ldr r3, [r4]
emit(0xe5933018) # ldr r3, [r3, #24] (GetEnv)
emit(0xe1a00004) # mov r0, r4
emit(0xe1a0100d) # mov r1, sp (&env)
emit(0xe3002006) # movw r2, #6
emit(0xe3402001) # movt r2, #1 (0x10006 = JNI_VERSION_1_6)
emit(0xe12fff33) # blx r3

emit(0xe59d5000) # ldr r5, [sp] (env)
emit(0xe5956000) # ldr r6, [r5] (*env)
emit(0xe5963018) # ldr r3, [r6, #24] (FindClass)
emit(0xe1a00005) # mov r0, r5
emit(arm_adr(1, cur(), str_proc_off)) # adr r1, "android/os/Process"
emit(0xe12fff33) # blx r3 (r0 = jclass)

emit(0xe1a01000) # mov r1, r0 (jclass)
emit(arm_adr(2, cur(), str_send_off)) # adr r2, "sendSignal"
emit(0xe58d2004) # str r2, [sp, #4]
emit(arm_adr(2, cur(), str_sig_off))  # adr r2, "(II)V"
emit(0xe58d2008) # str r2, [sp, #8]
emit(arm_adr(2, cur(), hook_off))     # adr r2, hook_sendSignal
emit(0xe58d200c) # str r2, [sp, #12]
emit(0xe28d2004) # add r2, sp, #4 (&gMethods)
emit(0xe3a03001) # mov r3, #1
emit(0xe1a00005) # mov r0, r5 (env)
emit(0xe596c35c) # ldr r12, [r6, #0x35c] (RegisterNatives)
emit(0xe12fff3c) # blx r12

emit(0xe3000006) # movw r0, #6
emit(0xe3400001) # movt r0, #1
emit(0xe28dd018) # add sp, sp, #24
emit(0xe8bd8070) # pop {r4, r5, r6, pc}

jni_code = b"".join(struct.pack("<I", w) for w in insns)
assert jni_off + len(jni_code) <= str_proc_off

# --- 3. Build .plt at 0x0200 ---
# PLT0 (20 bytes):
#   str lr, [sp, #-4]!     -> e52de004
#   ldr lr, [pc, #4]       -> e59fe004 (loads (gotplt+4 - (plt+12))? No, standard ARM PLT:)
#   add lr, pc, lr         -> e08fe00e
#   ldr pc, [lr, #8]!      -> e5bef008
#   .word gotplt - (plt+16)
got_plt_rel = VADDR_GOTPLT - (OFF_PLT + 16)
plt0 = struct.pack("<IIIIi",
    0xe52de004,
    0xe59fe004,
    0xe08fe00e,
    0xe5bef008,
    got_plt_rel
)
# PLT[0] for kill at 0x0214:
#   add ip, pc, #0         -> e28fc000 (ip = 0x0214 + 8 = 0x021c)
#   add ip, ip, #(got_off & 0xff000) -> e28cc600 (if 0x2000-0x21c < 0x1000, wait: 0x210c - 0x21c = 0x1ef0)
# Easier:
#   ldr ip, [pc, #0]       -> e59fc000 (loads offset from 0x021c)
#   add pc, pc, ip? No: ldr ip, [pc, #4]; add ip, pc, ip; ldr pc, [ip]
#   0x0214: add ip, pc, #0x1000 (0xe28fc601? No: ror 12 -> 0x1000 is 0x01 ror 20 -> 0xa01! Wait: 0x1000 = 1 << 12 -> rot=10 (20 bits), imm=1 -> 0xe28fca01)
# Let's verify exact offset: 0x0214+8 = 0x021c. got.plt[3] is at 0x210c. 0x210c - 0x021c = 0x1ef0 = 0x1000 + 0xef0.
# 0xe28fca01 = add ip, pc, #0x1000 (ip = 0x121c)
# 0xe28cc00e? No, 0xef0 = 0xe00 + 0xf0 -> add ip, ip, #0xe00 (0xe28cccf0? 0x0e ror 24 = 0xe00 -> rot=12 imm=0x0e -> 0xe28ccc0e)
# 0xe5bcf0f0 = ldr pc, [ip, #0xf0]! (0x121c + 0xe00 + 0xf0 = 0x210c!)
plt1 = struct.pack("<III",
    0xe28fca01, # add ip, pc, #0x1000
    0xe28ccc0e, # add ip, ip, #0xe00
    0xe5bcf0f0  # ldr pc, [ip, #0xf0]! -> ip = &got.plt[3], pc = *ip
)
plt = plt0 + plt1

# --- 4. ELF tables ---
# .dynsym: [0]=UNDEF, [1]=JNI_OnLoad (STT_FUNC=2, STB_GLOBAL=1 -> 0x12, shndx=1, val=jni_off), [2]=kill (0x12, shndx=0)
dynsym = (
    struct.pack("<IIIBBH", 0, 0, 0, 0, 0, 0) +
    struct.pack("<IIIBBH", dynstr.index(b"JNI_OnLoad"), jni_off, len(jni_code), 0x12, 0, 1) +
    struct.pack("<IIIBBH", dynstr.index(b"kill"), 0, 0, 0x12, 0, 0)
)
# .hash (SysV hash: nbucket=1, nchain=3, bucket=[1], chain=[0, 2, 0])
# Wait: elf_hash("JNI_OnLoad") % 1 = 0 -> bucket[0]=1 -> chain[1]=2 -> chain[2]=0! (Matches all 2 symbols!)
hash_tbl = struct.pack("<IIIIII", 1, 3, 1, 0, 2, 0)

# .rel.plt: r_offset = VADDR_GOTPLT + 12 (0x210c), r_info = (2 << 8) | 22 (R_ARM_JUMP_SLOT=22)
rel_plt = struct.pack("<II", VADDR_GOTPLT + 12, (2 << 8) | 22)

# .dynamic
def dyn_ent(tag, val):
    return struct.pack("<II", tag, val)
dynamic = b"".join([
    dyn_ent(1, dynstr.index(b"libc.so")), # DT_NEEDED
    dyn_ent(4, OFF_HASH),                  # DT_HASH
    dyn_ent(5, OFF_DYNSTR),                # DT_STRTAB
    dyn_ent(6, OFF_DYNSYM),                # DT_SYMTAB
    dyn_ent(10, len(dynstr)),              # DT_STRSZ
    dyn_ent(11, 16),                       # DT_SYMENT
    dyn_ent(3, VADDR_GOTPLT),              # DT_PLTGOT
    dyn_ent(2, len(rel_plt)),              # DT_PLTRELSZ
    dyn_ent(20, 17),                       # DT_PLTREL = DT_REL
    dyn_ent(23, OFF_RELPLT),               # DT_JMPREL
    dyn_ent(30, 8),                        # DT_FLAGS = DF_BIND_NOW
    dyn_ent(0, 0),                         # DT_NULL
])

# .got.plt: [0]=VADDR_DYNAMIC, [1]=0, [2]=0, [3]=OFF_PLT (resolver fallback)
got_plt = struct.pack("<IIII", VADDR_DYNAMIC, 0, 0, OFF_PLT)

# --- 5. Assemble 8KB file (0x0000..0x1000 RX, 0x1000..0x2000 RW) ---
buf = bytearray(0x2000)
buf[OFF_HASH:OFF_HASH+len(hash_tbl)] = hash_tbl
buf[OFF_DYNSYM:OFF_DYNSYM+len(dynsym)] = dynsym
buf[OFF_DYNSTR:OFF_DYNSTR+len(dynstr)] = dynstr
buf[OFF_RELPLT:OFF_RELPLT+len(rel_plt)] = rel_plt
buf[OFF_PLT:OFF_PLT+len(plt)] = plt
buf[hook_off:hook_off+len(hook_code)] = hook_code
buf[jni_off:jni_off+len(jni_code)] = jni_code
buf[str_proc_off:str_proc_off+len(str_Process)] = str_Process
buf[str_send_off:str_send_off+len(str_sendSignal)] = str_sendSignal
buf[str_sig_off:str_sig_off+len(str_sig)] = str_sig

buf[FILE_DYNAMIC:FILE_DYNAMIC+len(dynamic)] = dynamic
buf[FILE_GOTPLT:FILE_GOTPLT+len(got_plt)] = got_plt

# Section headers at 0x04A0
# Android 9 linker needs:
#   SH[0] = NULL
#   SH[1] = SHT_DYNAMIC (.dynamic), sh_link must point to SHT_STRTAB (.dynstr) -> index 2
#   SH[2] = SHT_STRTAB (.dynstr) covering OFF_DYNSTR
#   SH[3] = SHT_STRTAB (.shstrtab)
# shstr table: \0.dynamic\0.dynstr\0.shstrtab\0
#   idx 0=\0, idx 1=.dynamic, idx 10=.dynstr, idx 17=.shstrtab
OFF_SHSTR = 0x0460
shstr = b"\x00.dynamic\x00.dynstr\x00.shstrtab\x00"
# indices: .dynamic=1, .dynstr=10, .shstrtab=17
buf[OFF_SHSTR:OFF_SHSTR+len(shstr)] = shstr
OFF_SHDRS = 0x0490  # 4 * 40 = 160 bytes -> 0x0490..0x0530

# SHT_NULL
sh0 = struct.pack("<IIIIIIIIII", 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)
# SHT_DYNAMIC: sh_name=1, sh_type=6, sh_flags=3, sh_link=2 (-> .dynstr), sh_addralign=4, sh_entsize=8
sh1 = struct.pack("<IIIIIIIIII", 1, 6, 3, VADDR_DYNAMIC, FILE_DYNAMIC, len(dynamic), 2, 0, 4, 8)
# SHT_STRTAB (.dynstr): sh_name=10, sh_type=3, sh_flags=2 (SHF_ALLOC)
#   sh_addr=OFF_DYNSTR (it's in RX load segment), sh_offset=OFF_DYNSTR, sh_size=len(dynstr)
sh2 = struct.pack("<IIIIIIIIII", 10, 3, 2, OFF_DYNSTR, OFF_DYNSTR, len(dynstr), 0, 0, 1, 0)
# SHT_STRTAB (.shstrtab): sh_name=17, sh_type=3, sh_flags=0
sh3 = struct.pack("<IIIIIIIIII", 17, 3, 0, 0, OFF_SHSTR, len(shstr), 0, 0, 1, 0)
shdrs = sh0 + sh1 + sh2 + sh3
buf[OFF_SHDRS:OFF_SHDRS+len(shdrs)] = shdrs

# Phdrs:
# [0] PT_LOAD RX: off=0, vaddr=0, filesz=0x1000, memsz=0x1000, flags=5 (R|X), align=0x1000
# [1] PT_LOAD RW: off=0x1000, vaddr=0x2000, filesz=0x1000, memsz=0x1000, flags=6 (R|W), align=0x1000
# [2] PT_DYNAMIC: off=0x1000, vaddr=0x2000, filesz=len(dynamic), memsz=len(dynamic), flags=6, align=4
phdrs = (
    struct.pack("<IIIIIIII", 1, 0, 0, 0, 0x1000, 0x1000, 5, 0x1000) +
    struct.pack("<IIIIIIII", 1, 0x1000, 0x2000, 0x2000, 0x1000, 0x1000, 6, 0x1000) +
    struct.pack("<IIIIIIII", 2, 0x1000, 0x2000, 0x2000, len(dynamic), len(dynamic), 6, 4)
)
# Ehdr: ET_DYN=3, EM_ARM=40 (e_shentsize=40, e_shnum=4, e_shstrndx=3)
ehdr = struct.pack("<16sHHIIIIIHHHHHH",
    b"\x7fELF\x01\x01\x01\x00" + b"\x00"*8,
    3, 40, 1, 0, 52, OFF_SHDRS, 0x05000000, 52, 32, 3, 40, 4, 3
)
buf[0:52] = ehdr
buf[52:52+len(phdrs)] = phdrs

out = r"C:\Users\Nitro\.gemini\antigravity\brain\71206295-71c6-48a8-ba07-4c9c5c403877\scratch\libtvpatch.so"
with open(out, "wb") as fh:
    fh.write(buf)
print("Wrote", out, len(buf), "bytes")
