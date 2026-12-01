package com.sample.java.specialist.issue339;

public class JavaPuzzler2 {
    public static class WelcomeScript {
        static {
            var hello = Thread.startVirtualThread(() -> 
                System.out.println("Hello World!"));
            
            try {
                hello.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
    
    public static void main(String... args) {
        new WelcomeScript();
    }
}
