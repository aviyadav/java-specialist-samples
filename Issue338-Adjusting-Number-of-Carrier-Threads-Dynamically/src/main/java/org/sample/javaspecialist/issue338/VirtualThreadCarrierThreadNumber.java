package org.sample.javaspecialist.issue338;

import jdk.management.VirtualThreadSchedulerMXBean;
import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.util.stream.Gatherers;
import java.util.stream.IntStream;

public class VirtualThreadCarrierThreadNumber {
    public static void main(String[] args) throws InterruptedException {
        // since java 24
        var vt = ManagementFactory.getPlatformMXBean(VirtualThreadSchedulerMXBean.class);
        System.out.printf("%s: %s%n", vt, countCarriers());
        
        vt.setParallelism(24);
        System.out.printf("%s: %s%n", vt, countCarriers());
        
        vt.setParallelism(1);
        System.out.printf("%s: %s%n", vt, countCarriers());
        
        System.out.println("Sleeping for 62 seconds");
        for (int i = 0; i < 62; i++) {
            if ((i + 1) % 10 == 0) 
                System.out.print('#');
            else
                System.out.print('.');
            
            Thread.sleep(Duration.ofSeconds(1));
        }
        
        System.out.println();
        System.out.printf("%s: %s%n", vt, countCarriers());
        
        try {
            vt.setParallelism(0); // parallelism must be at least 1
        } catch (IllegalArgumentException e) {
            System.out.println(e); // expected
        }
    }
    
    private static int countCarriers() {
        return IntStream.range(0, 100_000)
                .boxed()
                .gather(Gatherers.mapConcurrent(10_000, i -> Thread.currentThread().toString().replaceAll(".*@", "")))
                .distinct()
                .toList()
                .size();
    }
}
