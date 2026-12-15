#!/bin/bash
set -eu
: "${NEWPIPE:?NewPipe v0.29.3 checkout required}" "${OUT:?output directory required}"
test "$(git -C "$NEWPIPE" rev-parse HEAD)" = 8e15d04efea1285839c9e1f9fcd0792d8476770b
mkdir -p "$OUT"
echo 'package org.schabi.newpipe; public class BuildConfig {public static final boolean DEBUG=false;}' > "$OUT/BuildConfig.java"
echo 'package android.util; public class Log {public static void d(String t,String m){} public static void e(String t,String m){}}' > "$OUT/Log.java"
echo 'package org.schabi.newpipe.streams.io;
public class SharpStream extends java.io.RandomAccessFile {
 public SharpStream(String p)throws java.io.IOException {super(p,"rw");}
 public void close(){try{super.close();}catch(java.io.IOException e){throw new java.io.UncheckedIOException(e);}}
}' > "$OUT/SharpStream.java"
javac -d "$OUT" "$OUT"/{SharpStream,Log,BuildConfig}.java "$(dirname "$0")/DownloadMission.java" "$NEWPIPE/app/src/main/java/us/shandian/giga/get/DownloadRunnable.java"
