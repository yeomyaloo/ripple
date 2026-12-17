package com.ripple.util;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;

/** 파일 헬퍼. */
public final class Files2 {
    private Files2() {
    }

    public static String read(Path p) {
        try {
            return Files.readString(p, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static List<String> lines(Path p) {
        try {
            return Files.readAllLines(p, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static void write(Path p, String s) {
        writeBytes(p, s.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 파일을 통째로 바꿔 쓴다 — 같은 폴더의 임시 파일에 다 쓴 뒤 이름을 바꿔치기한다. 쓰는 도중에 프로그램이 죽거나
     * 다른 프로세스가 읽어도, 보이는 것은 전 내용이거나 새 내용이다 (반쯤 쓴 파일은 생기지 않는다).
     */
    public static void writeBytes(Path p, byte[] data) {
        Path abs = p.toAbsolutePath();
        Path tmp = abs.resolveSibling("." + abs.getFileName() + "." + Long.toHexString(System.nanoTime()) + ".tmp");
        try {
            Files.createDirectories(abs.getParent());
            try {
                Files.write(tmp, data);
                replace(tmp, abs);
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** tmp 를 target 자리로 옮긴다. 윈도우에서는 누가 target 을 읽는 동안 잠깐 막히므로 몇 번 다시 해 본다. */
    public static void replace(Path tmp, Path target) throws IOException {
        for (int attempt = 0; ; attempt++) {
            try {
                Files.move(tmp, target, java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (java.nio.file.FileSystemException e) {
                if (attempt >= 20) {
                    throw e;
                }
                try {
                    Thread.sleep(25);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    private static final java.util.Map<String, Object> MONITORS = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * 읽어서 합친 뒤 다시 쓰는 작업을 한 번에 하나씩만 하게 한다 — 같은 프로세스의 다른 요청, 그리고 같은 파일을 쓰는
     * 다른 프로세스(대시보드와 채팅 서버)까지. 잠금 파일은 프로젝트가 아니라 임시 폴더에 둔다.
     */
    public static <T> T withLock(Path target, java.util.function.Supplier<T> body) {
        String key = target.toAbsolutePath().normalize().toString();
        synchronized (MONITORS.computeIfAbsent(key, k -> new Object())) {
            Path lock = Path.of(System.getProperty("java.io.tmpdir"), "ripple-locks", sha256(key).substring(0, 32) + ".lock");
            try {
                Files.createDirectories(lock.getParent());
                try (java.nio.channels.FileChannel ch = java.nio.channels.FileChannel.open(lock, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                     java.nio.channels.FileLock held = ch.lock()) {
                    return body.get();
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    public static synchronized void append(Path p, String s) {
        try {
            Files.createDirectories(p.toAbsolutePath().getParent());
            Files.writeString(p, s, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 줄바꿈을 LF 로 맞춘 내용의 SHA-256 — 운영체제(CRLF/LF)와 무관한 지문. */
    public static String sha256Normalized(Path p) {
        String s = read(p).replace("\r\n", "\n");
        return sha256(s);
    }

    public static String sha256(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** 경로를 / 구분자로. */
    public static String slash(Path p) {
        return p.toString().replace('\\', '/');
    }
}
