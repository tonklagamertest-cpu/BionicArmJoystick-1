
import json
from http.server import BaseHTTPRequestHandler, HTTPServer

import board
import busio
from adafruit_pca9685 import PCA9685

# -------------------------------
# PCA9685 SETTINGS
# -------------------------------

I2C_ADDRESS = 0x40
PWM_FREQUENCY = 50

UPPER_SERVO_CHANNEL = 0  # เซอร์โวบน: นิ้วกลาง + นิ้วนาง
LOWER_SERVO_CHANNEL = 1  # เซอร์โวล่าง: ดึงเอ็นทั้ง 5 นิ้ว

# -------------------------------
# SERVO CALIBRATION
# ปรับค่าหลังทดสอบกลไกโดยไม่มีโหลด
# -------------------------------

UPPER_MIN_US = 1400
UPPER_MAX_US = 1600

LOWER_MIN_US = 1400
LOWER_MAX_US = 1600

# กลับทิศการหมุนได้โดยเปลี่ยนเป็น True
UPPER_REVERSE = False
LOWER_REVERSE = False

# -------------------------------
# WIFI SERVER
# -------------------------------

SERVER_PORT = 8000

# -------------------------------
# INITIALIZE PCA9685
# -------------------------------

i2c = busio.I2C(board.SCL, board.SDA)
pca = PCA9685(i2c)
pca.frequency = PWM_FREQUENCY

# ปิดสัญญาณเซอร์โวเมื่อเริ่มโปรแกรม
pca.channels[UPPER_SERVO_CHANNEL].duty_cycle = 0
pca.channels[LOWER_SERVO_CHANNEL].duty_cycle = 0

# จำค่าล่าสุดที่ได้รับ
last_position = {
    "upper": None,
    "lower": None
}


def percent_to_pulse(percent, minimum, maximum, reverse=False):
    percent = max(0, min(100, float(percent)))

    if reverse:
        percent = 100 - percent

    return minimum + (maximum - minimum) * percent / 100


def set_servo(channel, pulse_us):
    period_us = 1000000 / PWM_FREQUENCY
    duty = int((pulse_us / period_us) * 65535)

    duty = max(0, min(65535, duty))
    pca.channels[channel].duty_cycle = duty


def move_hand(upper=None, lower=None):

    if upper is not None:
        pulse = percent_to_pulse(
            upper,
            UPPER_MIN_US,
            UPPER_MAX_US,
            UPPER_REVERSE
        )
        set_servo(UPPER_SERVO_CHANNEL, pulse)
        last_position["upper"] = float(upper)

    if lower is not None:
        pulse = percent_to_pulse(
            lower,
            LOWER_MIN_US,
            LOWER_MAX_US,
            LOWER_REVERSE
        )
        set_servo(LOWER_SERVO_CHANNEL, pulse)
        last_position["lower"] = float(lower)


class HandServer(BaseHTTPRequestHandler):

    def send_json(self, status, data):
        body = json.dumps(data).encode("utf-8")

        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type")
        self.end_headers()
        self.wfile.write(body)

    def do_OPTIONS(self):
        self.send_json(200, {"ok": True})

    def do_GET(self):

        if self.path == "/status":
            self.send_json(200, {
                "ok": True,
                "position": last_position
            })
        else:
            self.send_json(404, {"error": "Not found"})

    def do_POST(self):

        if self.path == "/move":
            try:
                length = int(self.headers.get("Content-Length", 0))
                data = json.loads(self.rfile.read(length))

                upper = data.get("upper")
                lower = data.get("lower")

                if upper is None and lower is None:
                    raise ValueError("No servo command")

                if upper is not None:
                    upper = float(upper)
                    if not 0 <= upper <= 100:
                        raise ValueError("upper must be 0-100")

                if lower is not None:
                    lower = float(lower)
                    if not 0 <= lower <= 100:
                        raise ValueError("lower must be 0-100")

                move_hand(upper, lower)

                self.send_json(200, {
                    "ok": True,
                    "position": last_position
                })

            except Exception as error:
                self.send_json(400, {
                    "ok": False,
                    "error": str(error)
                })

        elif self.path == "/hold":
            # ไม่เปลี่ยน PWM: ค้างตำแหน่งล่าสุด
            self.send_json(200, {
                "ok": True,
                "message": "Holding last position",
                "position": last_position
            })

        else:
            self.send_json(404, {"error": "Not found"})

    def log_message(self, format, *args):
        print("[HTTP]", format % args)


if __name__ == "__main__":
    server = HTTPServer(("0.0.0.0", SERVER_PORT), HandServer)

    print("--------------------------------")
    print("BIONIC HAND SERVER")
    print("Port:", SERVER_PORT)
    print("Upper servo: PCA9685 CH0")
    print("Lower servo: PCA9685 CH1")
    print("--------------------------------")

    try:
        server.serve_forever()

    except KeyboardInterrupt:
        print("Server stopped")

    finally:
        pca.channels[UPPER_SERVO_CHANNEL].duty_cycle = 0
        pca.channels[LOWER_SERVO_CHANNEL].duty_cycle = 0
        pca.deinit()
        server.server_close()

