# jaudiotagger: its desktop-only parts (images through java.awt and ImageIO, Swing) are never used here.
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.swing.**
-dontwarn javax.xml.bind.**
# It finds tag field classes by reflection.
-keep class org.jaudiotagger.** { *; }
