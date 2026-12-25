package com.maino.evolve;

interface IDeviceControlService {
    String getRuntimeInfo();
    String getWifiState();
    String setWifiEnabled(boolean enabled);
    String getBluetoothState();
    String setBluetoothEnabled(boolean enabled);
    String readSetting(String namespace, String key);
    String writeSetting(String namespace, String key, String value);
    void destroy() = 16777114;
}
