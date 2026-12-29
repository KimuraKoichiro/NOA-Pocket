package io.noa.pocket;

import java.nio.ByteBuffer;

// Test-only ARM instructions for a steady channel 2 square wave (~440 Hz).
public final class Tone {
    public static void install(ByteBuffer rom, int loopOffset) {
        int start = 320;
        rom.putInt(loopOffset, 0xea000000 | ((start - loopOffset - 8) / 4));
        rom.position(start);
        rom.putInt(0xe3a00301); // mov r0, #0x04000000
        int[] registers = {0x84, 0x80, 0x82, 0x68, 0x6c};
        int[] values = {0x80, 0x2277, 2, 0xf080, 0x86d6};
        int literals = start + 8 + registers.length * 8;
        for (int i=0; i<registers.length; i++) {
            int address = registers[i];
            rom.putInt(0xe59f1000 | (literals + 4*i - rom.position() - 8));
            rom.putInt(0xe1c010b0 | ((address & 0xf0) << 4) | (address & 15));
        }
        rom.putInt(0xeafffffe);
        for (int value : values) rom.putInt(value);
    }
}
