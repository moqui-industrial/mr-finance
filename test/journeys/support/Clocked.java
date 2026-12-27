package journeys;

import java.io.IOException;
import java.nio.file.*;
import java.util.Map;
import org.jetbrains.org.objectweb.asm.*;

/**
 * Points the compiled released classes at the journey clock (fake.Clock): each call of System.currentTimeMillis()
 * and of the no-argument now() of YearMonth, LocalDate, LocalDateTime, ZonedDateTime and Instant. The sources stay
 * as released; only the test build's class files change. Uses the ASM that the Kotlin compiler jar carries.
 *
 *   java -cp <kotlin-compiler-embeddable.jar>:<this> journeys.Clocked <classes folder>
 */
public final class Clocked {
    private static final Map<String, String> CALLS = Map.of(
        "java/lang/System.currentTimeMillis()J", "currentTimeMillis",
        "java/time/YearMonth.now()Ljava/time/YearMonth;", "yearMonth",
        "java/time/LocalDate.now()Ljava/time/LocalDate;", "localDate",
        "java/time/LocalDateTime.now()Ljava/time/LocalDateTime;", "localDateTime",
        "java/time/ZonedDateTime.now()Ljava/time/ZonedDateTime;", "zonedDateTime",
        "java/time/Instant.now()Ljava/time/Instant;", "instant");

    public static void main(String[] args) throws IOException {
        int[] count = {0};
        try (var files = Files.walk(Path.of(args[0]))) {
            for (Path p : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".class"))::iterator) {
                ClassReader reader = new ClassReader(Files.readAllBytes(p));
                ClassWriter writer = new ClassWriter(reader, 0);
                int before = count[0];
                reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
                    @Override public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                        return new MethodVisitor(Opcodes.ASM9, super.visitMethod(access, name, desc, sig, ex)) {
                            @Override public void visitMethodInsn(int op, String owner, String method, String d, boolean itf) {
                                String to = op == Opcodes.INVOKESTATIC ? CALLS.get(owner + "." + method + d) : null;
                                if (to == null) { super.visitMethodInsn(op, owner, method, d, itf); return; }
                                count[0]++;
                                super.visitMethodInsn(op, "fake/Clock", to, d, false);
                            }
                        };
                    }
                }, 0);
                if (count[0] != before) Files.write(p, writer.toByteArray());
            }
        }
        if (count[0] == 0) throw new IllegalStateException("No clock read found in " + args[0]);
        System.out.println("# clock: " + count[0] + " clock reads of the released classes use the journey clock");
    }
}
