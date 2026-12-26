package com.maino.evolve;

interface IDeviceControlService {
    String getRuntimeInfo() = 1;
    String getWifiState() = 2;
    String setWifiEnabled(boolean enabled) = 3;
    String getBluetoothState() = 4;
    String setBluetoothEnabled(boolean enabled) = 5;
    String readSetting(String namespace, String key) = 6;
    String writeSetting(String namespace, String key, String value) = 7;
    void destroy() = 16777114;
}
