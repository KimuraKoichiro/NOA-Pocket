package io.noa.pocket;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import kotlin.Pair;
import kotlin.Unit;
import static io.noa.pocket.VersionsKt.*;

public class Recovery {
    private static Vault addRom(Game g, int n, String type) {
        byte[] bytes = new byte[1024];
        bytes[0] = (byte)n;
        return add(g, bytes, Map.of("sha",VaultKt.sha(bytes),"type",type));
    }
    private static byte[] oldBytes() {
        byte[] bytes = new byte[32768];
        Arrays.fill(bytes, (byte)0x52);
        return bytes;
    }
    @SafeVarargs private static Game change(Game g,Pair<String,String>... changes) {
        return g.change(changes);
    }
    public static void main(String[] args) throws Exception {
        var dir = new File(args[0]);
        var index = new File(dir,"index");
        if (args[1].equals("terminate")) {
            Game g = new Game(dir,Map.of());
            Vault previous = addRom(g,1,"SRAM");
            previous.save(oldBytes(),"srm",false);
            Vault duplicate = addRom(g,1,"SRAM");
            assert duplicate.getDir().equals(previous.getDir());
            g = change(g,new Pair<>("active",previous.getDir().getName()));
            var bad = addRom(g,2,"FLASH1M");
            try {
                trial(g,bad,(copy,bytes)->{throw new AssertionError("wrong type reached probe");});
                throw new AssertionError("wrong type accepted");
            } catch (IllegalArgumentException expected) {
                System.out.println("SRM, deduplication and incompatible type rejection PASS");
            }
            trial(g,addRom(g,3,"SRAM"),(copy,bytes)->{
                assert Arrays.equals(bytes,oldBytes());
                copy.save(new byte[32768],"sav",true);
                Runtime.getRuntime().halt(86);
                return Unit.INSTANCE;
            });
            throw new AssertionError("expected process exit");
        }
        Game g = new Game(dir,VaultKt.settings(index));
        var pending = new File(dir,"pending");
        assert pending.exists();
        recover(g);
        assert !pending.exists();
        var current=g.getCurrent();
        current.verify();
        assert current.getRom().toPath().toFile().exists();
        assert Files.readAllBytes(current.getRom().toPath())[0]==1;
        assert Arrays.equals(current.read(current.saves().get(0)),oldBytes());
        System.out.println("Forced JVM termination, recovery and original bytes PASS");
        File archive=new File(dir,"archive");
        assert archive.renameTo(new File(dir,"first-archive"));
        Files.writeString(archive.toPath(),"blocked");
        var next=addRom(g,4,"SRAM");
        try {
            trial(g,next,(copy,bytes)->{throw new AssertionError("archive failure ignored");});
            throw new AssertionError("backup failure ignored");
        } catch (Exception expected) {
            if (!(expected instanceof IOException)) throw expected;
            Game restart = new Game(dir,VaultKt.settings(index));
            recover(restart);
            assert restart.getCurrent().getDir().equals(current.getDir());
            assert Arrays.equals(restart.getCurrent().read(current.saves().get(0)),oldBytes());
            System.out.println("Archive copy failure, recovery and original bytes PASS");
        }
    }
}
