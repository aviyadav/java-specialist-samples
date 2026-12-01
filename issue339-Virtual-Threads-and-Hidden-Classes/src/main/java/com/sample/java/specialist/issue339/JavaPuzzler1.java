package com.sample.java.specialist.issue339;

public class JavaPuzzler1 {
    private static class WelcomeScript {
        static {
            Thread.startVirtualThread(() ->
                    System.out.println("Hello world"));
        }
    }
 
    public static void main(String... args) {
        new WelcomeScript();
    }
}
