package com.ondes.desktop;

/** Point d'entree : ne doit pas heriter de Application (lancement JavaFX sur le classpath). */
public class Launcher {
    public static void main(String[] args) {
        DesktopApp.launchApp(args);
    }
}
