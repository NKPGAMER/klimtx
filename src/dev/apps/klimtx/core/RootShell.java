package dev.apps.klimtx.core;

import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileReader;
import java.io.InputStreamReader;
import java.util.concurrent.TimeUnit;

public final class RootShell {
    private static final long DEFAULT_TIMEOUT_MS = 6000L;

    private RootShell() {}

    public static final class Result {
        public final int exitCode;
        public final String output;

        public Result(int exitCode, String output) {
            this.exitCode = exitCode;
            this.output = output != null ? output.trim() : "";
        }

        public boolean ok() {
            return exitCode == 0;
        }
    }

    public static boolean hasRoot() {
        Result res = exec("id", 3000L);
        return res.ok() && res.output.contains("uid=0");
    }

    public static Result exec(String cmd) {
        return exec(cmd, DEFAULT_TIMEOUT_MS);
    }

    public static Result exec(String cmd, long timeoutMs) {
        Process process = null;
        try {
            process = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
            final Process p = process;
            final StringBuilder sb = new StringBuilder();
            Thread readerThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    BufferedReader br = null;
                    try {
                        br = new BufferedReader(new InputStreamReader(p.getInputStream()));
                        String line;
                        while ((line = br.readLine()) != null) {
                            if (sb.length() > 0) sb.append('\n');
                            sb.append(line);
                        }
                    } catch (Throwable ignored) {
                    } finally {
                        if (br != null) {
                            try { br.close(); } catch (Throwable ignored) {}
                        }
                    }
                }
            }, "KlimtX-SuReader");
            readerThread.start();
            boolean finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                readerThread.join(200);
                return new Result(-2, "timeout");
            }
            readerThread.join(500);
            return new Result(process.exitValue(), sb.toString());
        } catch (Throwable t) {
            return new Result(-1, t.getMessage());
        } finally {
            if (process != null) {
                try { process.destroy(); } catch (Throwable ignored) {}
            }
        }
    }

    public static Result execBatch(String script) {
        return execBatch(script, DEFAULT_TIMEOUT_MS);
    }

    public static Result execBatch(String script, long timeoutMs) {
        Process process = null;
        try {
            process = Runtime.getRuntime().exec("su");
            DataOutputStream os = new DataOutputStream(process.getOutputStream());
            os.write(script.getBytes("UTF-8"));
            if (!script.endsWith("\n")) os.write('\n');
            os.writeBytes("exit\n");
            os.flush();
            os.close();

            final Process p = process;
            final StringBuilder sb = new StringBuilder();
            Thread readerThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    BufferedReader br = null;
                    try {
                        br = new BufferedReader(new InputStreamReader(p.getInputStream()));
                        String line;
                        while ((line = br.readLine()) != null) {
                            if (sb.length() > 0) sb.append('\n');
                            sb.append(line);
                        }
                    } catch (Throwable ignored) {
                    } finally {
                        if (br != null) {
                            try { br.close(); } catch (Throwable ignored) {}
                        }
                    }
                }
            }, "KlimtX-SuBatchReader");
            readerThread.start();
            boolean finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                readerThread.join(200);
                return new Result(-2, "timeout");
            }
            readerThread.join(500);
            return new Result(process.exitValue(), sb.toString());
        } catch (Throwable t) {
            return new Result(-1, t.getMessage());
        } finally {
            if (process != null) {
                try { process.destroy(); } catch (Throwable ignored) {}
            }
        }
    }

    public static String readFileDirect(String path, String def) {
        BufferedReader br = null;
        try {
            File f = new File(path);
            if (!f.canRead()) return def;
            br = new BufferedReader(new FileReader(f));
            String line = br.readLine();
            return line != null ? line.trim() : def;
        } catch (Throwable t) {
            return def;
        } finally {
            if (br != null) {
                try { br.close(); } catch (Throwable ignored) {}
            }
        }
    }

    public static String getProp(String key, String def) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            String val = (String) sp.getMethod("get", String.class, String.class).invoke(null, key, "");
            if (val != null && !val.trim().isEmpty()) {
                return val.trim();
            }
        } catch (Throwable ignored) {}
        return def;
    }

    public static boolean writeNode(String path, String value) {
        String safeVal = value.replace("'", "'\\''");
        Result res = exec("[ -e '" + path + "' ] && printf '%s\\n' '" + safeVal + "' > '" + path + "'");
        return res.ok();
    }
}
