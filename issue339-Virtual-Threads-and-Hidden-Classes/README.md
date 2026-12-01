# Issue 339 – Virtual Threads, Class-Initialization Deadlock, and Hidden Classes

Samples from [The JavaSpecialists' Newsletter Issue 339](https://www.javaspecialists.eu/archive/Issue339-Fun-Java-Puzzler-with-Virtual-Threads-and-Hidden-Classes.html).

The puzzle: a virtual thread is started from a `static` initializer and joins
it. The virtual thread then needs the very class whose initializer is still
running. That is a class-initialization deadlock, and it is real. It is not
fixed by the Java 26 carrier-thread change; only the hidden-class and
carrier-pool symptoms change.

## Source files

| File | Purpose |
| --- | --- |
| `JavaPuzzler1` | Starts a virtual thread from `<clinit>` and does not join it. Usually prints nothing because virtual threads are daemon threads. |
| `JavaPuzzler2` | Starts and joins the virtual thread from `<clinit>`. Deterministic deadlock: no output, process never exits. |
| `CarrierThreadMuncher` | Loads the deadlocking class once per carrier thread with a separate `ClassLoader`. On Java 25 this jams every carrier; on Java 26+ it does not. |
| `CarrierThreadMuncherHidden` | Same as `CarrierThreadMuncher`, but defines the class as a hidden class. Still jams the carriers on Java 27. |

## Root cause

`WelcomeScript.<clinit>` starts a virtual thread whose lambda body is compiled
as a static method of `WelcomeScript`. When the virtual thread runs that
method, the JVM must initialize `WelcomeScript` first. Initialization is
already in progress on the thread that called `new WelcomeScript()`, and that
thread is now blocked in `hello.join()`. Neither side can proceed.

On Java 25 the blocked virtual thread stays mounted, so it also holds its
carrier thread. On Java 26+ ([JDK-8369238](https://bugs.openjdk.org/browse/JDK-8369238),
verified here on JDK 27) the virtual thread is unmounted, which frees the
carrier but does **not** break the deadlock. Hidden classes still keep the
virtual thread mounted even on Java 27
([JDK-8398565](https://bugs.openjdk.org/browse/JDK-8398565)).

## Verified results

Tested on Windows with Oracle JDK 25.0.5 and Temurin JDK 27.0.1.1, compiled
with `--release 25`.

| Class | JDK 25 | JDK 27 |
| --- | --- | --- |
| `JavaPuzzler1` | No output; exits (0/20 runs printed) | No output; exits (0/20 runs printed) |
| `JavaPuzzler2` | No output; hangs | No output; hangs |
| `CarrierThreadMuncher` | No output; hangs | Prints `This is so cool!!!`; exits |
| `CarrierThreadMuncherHidden` | No output; hangs | No output; hangs |

`JavaPuzzler1` is a race: the virtual thread is a daemon, and the JVM shuts
down when `main` returns. It is possible, though unlikely, for the virtual
thread to print before shutdown completes. "Usually nothing" is not a
guarantee.

`JavaPuzzler2` cannot print the message on any current JDK. The virtual thread
is blocked before it reaches `System.out.println`, and `main` waits for it
forever.

`CarrierThreadMuncher` exits on Java 26+ because every remaining thread is a
daemon. The initializer threads and their deadlocked virtual threads are still
there; the JVM just does not wait for them.

## Why you might see "Hello World!" every time

This module used to declare `Issue339` as its `exec.mainClass`, and an old
`Issue339.class` was left in `target/classes`. That class did nothing except
print:

```text
Hello World!
```

Running the project through an IDE or `mvn exec:java` therefore ran that
placeholder, not the puzzler. The stale class and the `exec.mainClass`
property have been removed, so a class must now be named explicitly. Check
your IDE run configuration too: it may still point at `Issue339`.

Other ways to see output that looks wrong:

* Running `JavaPuzzler1` and winning the shutdown race (see above).
* Running `CarrierThreadMuncher` on Java 26 or newer, where `This is so
  cool!!!` is the expected result.
* Running a cached/old build. Use a clean output directory.

## Build and run

PowerShell (Windows):

```powershell
$out = "out"
Remove-Item -Recurse -Force $out -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Path $out | Out-Null
javac --release 25 -d $out (Get-ChildItem -Recurse -Filter *.java src/main/java).FullName

java -cp $out com.sample.java.specialist.issue339.JavaPuzzler1
```

The other three samples do not terminate on at least one JDK, so run them one
at a time and stop them with `Ctrl+C` when expected:

```powershell
java -cp $out com.sample.java.specialist.issue339.JavaPuzzler2
java -cp $out com.sample.java.specialist.issue339.CarrierThreadMuncher
java -cp $out com.sample.java.specialist.issue339.CarrierThreadMuncherHidden
```

Maven (Windows or Linux; there is no default main class):

```powershell
mvn -q clean compile
mvn -q exec:java -Dexec.mainClass=com.sample.java.specialist.issue339.JavaPuzzler2
```

### Linux/macOS

Build:

```bash
rm -rf out
mkdir -p out
javac --release 25 -d out $(find src/main/java -name '*.java')
```

Run `JavaPuzzler1`:

```bash
java -cp out com.sample.java.specialist.issue339.JavaPuzzler1
```

Run the other three one at a time, stopping them with `Ctrl+C` when expected:

```bash
java -cp out com.sample.java.specialist.issue339.JavaPuzzler2
java -cp out com.sample.java.specialist.issue339.CarrierThreadMuncher
java -cp out com.sample.java.specialist.issue339.CarrierThreadMuncherHidden
```

To inspect the deadlock, start `JavaPuzzler2` in the background, then dump it:

```bash
java -cp out com.sample.java.specialist.issue339.JavaPuzzler2 &
jcmd $! Thread.print
kill %1
```

## Inspecting the deadlock

Start `JavaPuzzler2` and take a thread dump while it hangs:

```powershell
jcmd <pid> Thread.print
```

On Java 25 the carrier thread shows the useful part:

```text
"ForkJoinPool-1-worker-1" ... daemon
   Carrying virtual thread #36
   ...
   Mounted virtual thread #36
      at ...JavaPuzzler2$WelcomeScript$$Lambda/...run(Unknown Source)
      - waiting on the Class initialization monitor for ...JavaPuzzler2$WelcomeScript
```

On Java 27 the virtual thread is unmounted: the carrier worker is idle and the
virtual-thread section of the dump shows only `VirtualThread.run`, with no clue
that class initialization is the cause.

## Layout

```text
issue339/
├── pom.xml
├── README.md
└── src/main/java/com/sample/java/specialist/issue339/
    ├── JavaPuzzler1.java
    ├── JavaPuzzler2.java
    ├── CarrierThreadMuncher.java
    └── CarrierThreadMuncherHidden.java
```

## Notes

* `pom.xml` targets Java 25. `CarrierThreadMuncher` also needs
  `jdk.management.VirtualThreadSchedulerMXBean` (Java 24+).
* Do not write a single runner that calls all four classes: two of them are
  intentionally non-terminating deadlocks.
* Carrier parallelism is read with the same MXBean used in
  [Issue 338](https://www.javaspecialists.eu/archive/Issue338-Adjusting-Number-of-Carrier-Threads-Dynamically.html).
