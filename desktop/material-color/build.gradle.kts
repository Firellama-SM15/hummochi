// Google's Material colour library (Apache-2.0, see LICENSE in the sources), copied from
// the Android app so album art produces the same colours on both.
plugins {
    id("java-library")
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

dependencies {
    compileOnly("com.google.errorprone:error_prone_annotations:2.36.0")
    implementation("androidx.annotation:annotation:1.9.1")
}
