package com.bee7.bubblefloat.shizuku;

interface IFreeformShellService {

    void destroy() = 16777114; // Destroy method defined by Shizuku server

    int amStart(String command) = 1; // Run an `am start / am stack move-task ...` command as the Shizuku identity; returns its exit code

    String run(String command) = 2; // Run a shell command and return its (bounded) stdout+stderr; used for the dumpsys task-id probe
}
