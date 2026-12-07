
#!/usr/bin/env python3
import socket
import subprocess
import board
import busio
from adafruit_pca9685 import PCA9685

# Bluetooth Classic SPP
RFCOMM_CHANNEL = 1
SPP_UUID = "00001101-0000-1000-8000-00805F9B34FB"

# PCA9685
PWM_FREQUENCY = 50
UPPER_CHANNEL = 0  # นิ้วกลาง + นิ้วนาง
LOWER_CHANNEL = 1  # เอ็นทั้ง 5 นิ้ว

# ค่าทดลองเบื้องต้น ต้องปรับเทียบกับกลไกจริง
UPPER_MIN_US = 1400
UPPER_MAX_US = 1600
LOWER_MIN_US = 1400
LOWER_MAX_US = 1600

UPPER_REVERSE = False
LOWER_REVERSE = False

# เริ่มต้นที่ 100% ต้องปรับตามทิศและระยะดึงจริง
ILY_POSITION = 100
OPEN_POSITION = 100

# เริ่มต้น PCA9685
i2c = busio.I2C(board.SCL, board.SDA)
pca = PCA9685(i2c)
pca.frequency = PWM_FREQUENCY

pca.channels[UPPER_CHANNEL].duty_cycle = 0
pca.channels[LOWER_CHANNEL].duty_cycle = 0


def set_servo(channel, percent, min_us, max_us, reverse=False):
    percent = max(0, min(100, float(percent)))

    if reverse:
        percent = 100 - percent

    pulse_us = min_us + (max_us - min_us) * percent / 100
    period_us = 1000000 / PWM_FREQUENCY
    duty = int(pulse_us / period_us * 65535)

    pca.channels[channel].duty_cycle = duty


def handle_command(command):
    command = command.strip().upper()

    if command == "P:ILY":
        set_servo(
            UPPER_CHANNEL,
            ILY_POSITION,
            UPPER_MIN_US,
            UPPER_MAX_US,
            UPPER_REVERSE
        )
        print("ILY: CH0 activated", flush=True)
        return "OK:ILY"

    if command == "P:OPEN":
        set_servo(
            LOWER_CHANNEL,
            OPEN_POSITION,
            LOWER_MIN_US,
            LOWER_MAX_US,
            LOWER_REVERSE
        )
        print("OPEN: CH1 activated", flush=True)
        return "OK:OPEN"

    return "ERR:UNKNOWN"


def main():
    # ลงทะเบียน Bluetooth Serial Port service
    subprocess.run(
        ["sdptool", "add", "--channel",
         str(RFCOMM_CHANNEL), "SP"],
        check=True
    )

    server = socket.socket(
        socket.AF_BLUETOOTH,
        socket.SOCK_STREAM,
        socket.BTPROTO_RFCOMM
    )

    server.bind(("", RFCOMM_CHANNEL))
    server.listen(1)

    print("BIONIC HAND BLUETOOTH READY", flush=True)
    print("Waiting for Android...", flush=True)

    try:
        while True:
            client, address = server.accept()
            print("Connected:", address, flush=True)

            with client:
                buffer = b""

                while True:
                    data = client.recv(128)

                    if not data:
                        break

                    buffer += data

                    while b"\n" in buffer:
                        line, buffer = buffer.split(b"\n", 1)

                        command = line.decode(
                            "utf-8"
                        ).strip()

                        response = handle_command(command)

                        client.sendall(
                            (response + "\n").encode("utf-8")
                        )

            print("Disconnected; PWM remains active", flush=True)

    finally:
        server.close()


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        print("Stopped")
