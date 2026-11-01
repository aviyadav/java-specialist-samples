# Issue 338 – Virtual threads and blocking file I/O

Samples that show how blocking file I/O on a virtual thread behaves with a
single carrier thread in Java 21 versus Java 23+.

## Background

`VirtualThreadFileBlockingDemo` reads from a named pipe (FIFO). A platform
thread acts as a slow disk and writes to the pipe after 3 seconds, so the
reader virtual thread is deterministically blocked inside
`FileInputStream.read()`.

* In Java 21/22, `java.io` wraps blocking I/O in
  `jdk.internal.misc.Blocker.begin()/end()`. When the virtual thread blocks,
  the virtual-thread scheduler **compensates** by adding a carrier thread.
  Other virtual threads keep running.
* Since Java 23, that compensation was removed from `java.io`. With a single
  carrier thread, the blocked reader occupies the only carrier and every
  other virtual thread is frozen.
* The demo runs a ticker virtual thread every 250 ms. If the ticker keeps
  ticking while the reader is blocked, the carrier was compensated. If it
  stops, the scheduler was starved.

`-XX:ActiveProcessorCount=1` is required: it simulates a single-core machine,
and the demo exits unless `availableProcessors() == 1`.

## Source files

| File | Requires | Purpose |
| --- | --- | --- |
| `VirtualThreadFileBlockingDemo` | Java 21+ | Shows that a blocking file read starves all virtual threads on Java 23+ when parallelism is 1. |
| `SaferVirtualThreadFileBlockingDemo` | Java 21+ (reflection is a no-op before Java 24) | Raises the scheduler parallelism to at least 2 on Java 24+, then runs the demo. |
| `VirtualThreadCarrierThreadNumber` | Java 24+ | Counts carrier threads while changing the scheduler parallelism. |

### `VirtualThreadFileBlockingDemo`

* Creates a temporary FIFO with `mkfifo`.
* Starts a virtual ticker thread with a single-thread scheduled executor.
* Starts a virtual reader thread that opens the FIFO and calls
  `FileInputStream.read()`; it blocks until the writer sends data.
* A platform thread ("slow-disk") waits 3 seconds, then writes 1024 bytes.
* Reports how many ticks happened while the reader was blocked.
* Expected: `OK` on Java 21/22, `STARVED` on Java 23+ with one carrier.

### `SaferVirtualThreadFileBlockingDemo`

* Uses reflection so the class still compiles and runs on Java 21.
* On Java 24+, obtains `jdk.management.VirtualThreadSchedulerMXBean` and, if
  `getParallelism()` is 1, calls `setParallelism(2)`.
* Then delegates to `VirtualThreadFileBlockingDemo`.
* On Java 21–23 the MXBean is absent, `ClassNotFoundException` is ignored,
  and the demo runs normally.
* Expected: `OK` on both Java 21 and Java 25, because Java 21 compensates and
  Java 24+ now has two carrier threads.

Note: the run message comes from the demo and says "compensated", but on
Java 24+ the safer class prevents starvation by giving the scheduler a second
carrier thread.

### `VirtualThreadCarrierThreadNumber`

* Uses `ManagementFactory.getPlatformMXBean(VirtualThreadSchedulerMXBean.class)`
  (Java 24+) and `java.util.stream.Gatherers.mapConcurrent` (Java 24+).
* `countCarriers()` starts 100,000 virtual threads and counts distinct carrier
  thread names.
* Prints the carrier count at parallelism 1, 24, and 1 again.
* Sleeps 62 seconds so the carrier pool can shrink, then prints again.
* Calls `setParallelism(0)` and expects `IllegalArgumentException`.
* Takes about 62 seconds to run.

## Layout

```text
Issue338/
├── pom.xml
├── README.md
└── src/main/java/org/sample/javaspecialist/issue338/
    ├── VirtualThreadFileBlockingDemo.java
    ├── SaferVirtualThreadFileBlockingDemo.java
    └── VirtualThreadCarrierThreadNumber.java
```

The `pom.xml` is standalone and targets Java 21. It excludes
`VirtualThreadCarrierThreadNumber` because that class needs Java 24 APIs.

## Prerequisites (Ubuntu)

* Linux with `mkfifo` (standard on Ubuntu).
* JDK 21 and JDK 25.
* Maven for the Java 21 build (optional; direct `javac` commands are below).

The commands assume this setup:

```bash
export JDK21="$HOME/sw/jdk-21"
export JDK25="$HOME/sw/jdk-25"
export MVN="$HOME/sw/apache-maven-3.9.16/bin/mvn"
```

Adjust the paths if your JDKs/Maven are installed elsewhere. For example,
`/usr/lib/jvm/java-21-openjdk-amd64` is also common.

If you need to install Temurin:

```bash
mkdir -p "$HOME/sw" && cd "$HOME/sw"

curl -fL -o jdk21.tar.gz \
  "https://api.adoptium.net/v3/binary/latest/21/ga/linux/x64/jdk/hotspot/normal/eclipse"
tar xzf jdk21.tar.gz && mv jdk-21* jdk-21

curl -fL -o jdk25.tar.gz \
  "https://api.adoptium.net/v3/binary/latest/25/ga/linux/x64/jdk/hotspot/normal/eclipse"
tar xzf jdk25.tar.gz && mv jdk-25* jdk-25
```

## Run with Java 21

`VirtualThreadCarrierThreadNumber` is **not** part of the Java 21 build; it
needs Java 24+ APIs.

### Maven (recommended)

```bash
cd /home/avinash/codebase/misc/Issue338

JAVA_HOME="$JDK21" "$MVN" clean compile

"$JDK21/bin/java" -XX:ActiveProcessorCount=1 \
  -cp target/classes \
  org.sample.javaspecialist.issue338.VirtualThreadFileBlockingDemo

"$JDK21/bin/java" -XX:ActiveProcessorCount=1 \
  -cp target/classes \
  org.sample.javaspecialist.issue338.SaferVirtualThreadFileBlockingDemo
```

### Direct javac

```bash
cd /home/avinash/codebase/misc/Issue338
OUT=target/classes-jdk21
rm -rf "$OUT" && mkdir -p "$OUT"

"$JDK21/bin/javac" -d "$OUT" \
  src/main/java/org/sample/javaspecialist/issue338/VirtualThreadFileBlockingDemo.java \
  src/main/java/org/sample/javaspecialist/issue338/SaferVirtualThreadFileBlockingDemo.java

"$JDK21/bin/java" -XX:ActiveProcessorCount=1 -cp "$OUT" \
  org.sample.javaspecialist.issue338.VirtualThreadFileBlockingDemo

"$JDK21/bin/java" -XX:ActiveProcessorCount=1 -cp "$OUT" \
  org.sample.javaspecialist.issue338.SaferVirtualThreadFileBlockingDemo
```

### Expected on Java 21

```text
Ticks whilst reader was blocked: 12 (expected ~12)
OK: carrier was compensated, other virtual threads kept running
```

## Run with Java 25

Java 25 can compile and run all three classes.

### Compile all three

```bash
cd /home/avinash/codebase/misc/Issue338
OUT=target/classes-jdk25
rm -rf "$OUT" && mkdir -p "$OUT"

"$JDK25/bin/javac" -d "$OUT" \
  src/main/java/org/sample/javaspecialist/issue338/*.java
```

### `VirtualThreadFileBlockingDemo`

```bash
"$JDK25/bin/java" -XX:ActiveProcessorCount=1 -cp "$OUT" \
  org.sample.javaspecialist.issue338.VirtualThreadFileBlockingDemo
```

Expected: the ticker stops while the reader is blocked.

```text
Ticks whilst reader was blocked: 0 (expected ~12)
STARVED: the single carrier was stuck in file I/O
```

### `SaferVirtualThreadFileBlockingDemo`

```bash
"$JDK25/bin/java" -XX:ActiveProcessorCount=1 -cp "$OUT" \
  org.sample.javaspecialist.issue338.SaferVirtualThreadFileBlockingDemo
```

Expected: the ticker keeps running because parallelism is raised to 2.

```text
Ticks whilst reader was blocked: 12 (expected ~12)
OK: carrier was compensated, other virtual threads kept running
```

### `VirtualThreadCarrierThreadNumber`

```bash
"$JDK25/bin/java" -XX:ActiveProcessorCount=1 -cp "$OUT" \
  org.sample.javaspecialist.issue338.VirtualThreadCarrierThreadNumber
```

Expected: parallelism 1 → 24 → 1, then an `IllegalArgumentException` for 0.
The run takes about 62 seconds.

```text
[parallelism=1, size=1, mounted=0, queued=0]: 1
[parallelism=24, size=24, mounted=0, queued=0]: 24
[parallelism=1, size=24, mounted=0, queued=0]: 1
Sleeping for 62 seconds
.........#.........#.........#.........#.........#.........#..
[parallelism=1, size=1, mounted=0, queued=0]: 1
java.lang.IllegalArgumentException
```

## Notes

* Run these samples on Linux/WSL, not native Windows: the demo calls
  `mkfifo`.
* `-XX:ActiveProcessorCount=1` is mandatory for both file-blocking demos.
* The Maven POM targets Java 21 and excludes the carrier-thread sample. Use
  the direct `javac` commands above when building with Java 25.
* `SaferVirtualThreadFileBlockingDemo` calls `setParallelism(int)`, which is
  the actual method name on `VirtualThreadSchedulerMXBean`.
