package com.ripple.log;

import com.ripple.util.Files2;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 결정 기록 work/decisions.tsv — 한 줄 = 한 결정, 추가만(append-only).
 * 열: ts, session, phase, decision, why, evidence, result. 스프레드시트 수식 주입(=,+,-,@)을 막는다.
 */
public final class DecisionLog {
    public static final String HEADER = "ts\tsession\tphase\tdecision\twhy\tevidence\tresult\n";
    private final Path file;

    public DecisionLog(Path workDir) {
        this.file = workDir.resolve("decisions.tsv");
    }

    public synchronized void record(String ts, String session, String phase, String decision, String why, String evidence,
                                    String result) {
        if (!Files.exists(file)) {
            Files2.append(file, HEADER);
        }
        Files2.append(file, String.join("\t", safe(ts), safe(session), safe(phase), safe(decision), safe(why), safe(evidence),
                safe(result)) + "\n");
    }

    public static String safe(String s) {
        if (s == null) {
            return "";
        }
        String t = s.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ');
        if (t.length() > 400) {
            t = t.substring(0, 400) + "…";
        }
        if (!t.isEmpty() && "=+-@".indexOf(t.charAt(0)) >= 0) {
            t = "'" + t;
        }
        return t;
    }

    public Path file() {
        return file;
    }
}
