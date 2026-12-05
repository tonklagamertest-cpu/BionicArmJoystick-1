#!/usr/bin/env python3
"""
Bluetooth RFCOMM receiver for Bionic Arm Joystick Android app.
Protocol: S:base,shoulder,elbow,gripper\\n
Servo channels on PCA9685: 0,1,2,3.
"""
import time
import bluetooth
import board
import busio
from adafruit_pca9685 import PCA9685
from adafruit_motor import servo

UUID = "00001101-0000-1000-8000-00805F9B34FB"
CHANNELS = [0, 1, 2, 3]
# Adjust each range after checking the mechanical limits of your printed arm.
LIMITS = [(10, 170), (15, 165), (15, 165), (20, 150)]
DEFAULTS = [90, 90, 90, 90]

i2c = busio.I2C(board.SCL, board.SDA)
pca = PCA9685(i2c)
pca.frequency = 50
servos = [servo.Servo(pca.channels[ch], min_pulse=500, max_pulse=2500) for ch in CHANNELS]
current = DEFAULTS[:]

def set_angles(values):
    global current
    safe = []
    for i, value in enumerate(values):
        lo, hi = LIMITS[i]
        angle = max(lo, min(hi, int(value)))
        safe.append(angle)
    for i, angle in enumerate(safe):
        servos[i].angle = angle
    current = safe

set_angles(DEFAULTS)
server = bluetooth.BluetoothSocket(bluetooth.RFCOMM)
server.bind(("", bluetooth.PORT_ANY))
server.listen(1)
port = server.getsockname()[1]
bluetooth.advertise_service(
    server, "BionicArmJoystick",
    service_id=UUID,
    service_classes=[UUID, bluetooth.SERIAL_PORT_CLASS],
    profiles=[bluetooth.SERIAL_PORT_PROFILE]
)
print(f"Bluetooth ready on RFCOMM port {port}; pair your Android phone with this Pi.")
try:
    while True:
        client, address = server.accept()
        print("Connected:", address)
        buffer = ""
        try:
            while True:
                data = client.recv(128)
                if not data:
                    break
                buffer += data.decode("utf-8", errors="ignore")
                while "\n" in buffer:
                    line, buffer = buffer.split("\n", 1)
                    line = line.strip()
                    if line.startswith("S:"):
                        try:
                            values = [int(x) for x in line[2:].split(",")]
                            if len(values) == 4:
                                set_angles(values)
                                print("Servo angles:", current)
                        except ValueError:
                            print("Bad command:", line)
        except OSError:
            pass
        finally:
            client.close()
            print("Disconnected")
except KeyboardInterrupt:
    pass
finally:
    for s in servos:
        s.angle = None
    pca.deinit()
    server.close()
