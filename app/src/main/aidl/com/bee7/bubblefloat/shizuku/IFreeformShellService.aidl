package com.bee7.bubblefloat.shizuku;

interface IFreeformShellService {

    void destroy() = 16777114; // Destroy method defined by Shizuku server

    int amStart(String command) = 1; // Run an `am start ...` command as the Shizuku identity; returns its exit code
}
