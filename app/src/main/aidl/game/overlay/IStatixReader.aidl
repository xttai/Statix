package game.overlay;

interface IStatixReader {
    String frames() = 0;
    String gpuFrequency() = 1;
    String gpuUsage() = 2;
    String cpuUsage() = 3;
    void destroy() = 16777114;
}
