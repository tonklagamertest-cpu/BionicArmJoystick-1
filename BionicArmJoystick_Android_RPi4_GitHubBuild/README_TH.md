# Bionic Arm Joystick — Android + Raspberry Pi 4

โปรเจกต์ต้นแบบสำหรับแขนกล 4 เซอร์โว: MG90S x2 และ MG996R x2
- Android ส่งคำสั่งผ่าน Bluetooth Classic (SPP/RFCOMM)
- Raspberry Pi 4 รับคำสั่งด้วย Python
- PCA9685 สร้างสัญญาณ PWM ให้เซอร์โว 4 ตัว
- จอยซ้ายควบคุมฐาน/ไหล่, จอยขวาควบคุมข้อศอก/กริปเปอร์

## 1) ต่อวงจร (สำคัญ)
ใช้ PCA9685:
- Pi 4 pin 1 (3.3V) -> PCA9685 VCC
- Pi 4 pin 3 (GPIO2/SDA) -> SDA
- Pi 4 pin 5 (GPIO3/SCL) -> SCL
- Pi 4 pin 6 (GND) -> GND
- แหล่งจ่ายเซอร์โวภายนอก 5–6V ขั้วบวก -> V+ ของ PCA9685
- ขั้วลบแหล่งจ่าย -> GND ของ PCA9685 และต้องต่อกราวด์ร่วมกับ Pi
- เซอร์โวเสียบช่อง 0,1,2,3 ตามลำดับ: ฐาน, ไหล่, ข้อศอก, กริปเปอร์

**ห้ามจ่ายไฟ MG996R จากขา 5V ของ Raspberry Pi** ใช้แหล่งจ่ายแยกที่จ่ายกระแสได้เพียงพอ (โดยทั่วไปควรเผื่อกระแสกระชากรวมหลายแอมป์) และตรวจขั้วสายเซอร์โวก่อนเปิดไฟ

## 2) ตั้งค่า Raspberry Pi OS
เปิด I2C ด้วย `sudo raspi-config` > Interface Options > I2C > Enable

ติดตั้งแพ็กเกจ:
```bash
sudo apt update
sudo apt install -y python3-bluez python3-pip python3-smbus i2c-tools
sudo pip3 install adafruit-circuitpython-pca9685 adafruit-circuitpython-motor
```
ถ้า pip แจ้ง externally-managed-environment ให้ใช้ virtual environment ตามแนวทาง Raspberry Pi OS แล้วติดตั้งแพ็กเกจใน venv

จับคู่โทรศัพท์:
```bash
bluetoothctl
power on
agent on
default-agent
discoverable on
pairable on
```
จากนั้นเปิด Bluetooth ใน Android > เลือกชื่อ Raspberry Pi > Pair (ยืนยันรหัส)

รันเซิร์ฟเวอร์:
```bash
sudo python3 arm_bluetooth.py
```
หากติดตั้ง PyBluez ไม่ได้บน Raspberry Pi OS รุ่นใหม่ ให้บอกเวอร์ชัน OS เพื่อปรับตัวรับ Bluetooth ให้ตรงรุ่น BlueZ

## 3) เปิดแอป Android
เปิดโฟลเดอร์นี้ด้วย Android Studio แล้วกด Run บนโทรศัพท์ Android
อนุญาต Bluetooth, เลือก Raspberry Pi จากรายการอุปกรณ์ที่ Pair แล้ว และกดเชื่อมต่อ

## 4) สร้าง APK
Android Studio > Build > Build Bundle(s) / APK(s) > Build APK(s)

## 5) ปรับทิศทางและระยะ
ใน `arm_bluetooth.py` แก้ `LIMITS` ให้ตรงกับกลไกจริง ห้ามเริ่มที่ 0–180 องศาทันที
ทดสอบทีละเซอร์โวโดยถอดโหลด/ยกแขนให้พ้นสิ่งกีดขวาง ตั้งมุมกลางและตรวจทิศทางก่อนประกอบใช้งานจริง

## รูปแบบคำสั่ง Bluetooth
`S:90,90,90,90\n`
เรียงเป็น ฐาน, ไหล่, ข้อศอก, กริปเปอร์


## Build APK โดยไม่ต้องมีคอมพิวเตอร์ (ใช้มือถือ + GitHub Actions)
1. แตก ZIP นี้บนมือถือ
2. เข้า https://github.com แล้วสมัคร/เข้าสู่ระบบ
3. สร้าง Repository ใหม่ ตั้งชื่อ `BionicArmJoystick` และเลือก Public หรือ Private
4. อัปโหลดไฟล์และโฟลเดอร์ทั้งหมดภายในโปรเจกต์ที่แตก ZIP แล้วไปยัง Repository (ต้องคงโฟลเดอร์ `.github/workflows` ไว้ด้วย)
5. เปิดแท็บ Actions ของ Repository แล้วเลือก `Build Android APK` > `Run workflow`
6. เมื่อทำงานเสร็จ เปิดรายการ workflow run ล่าสุด แล้วดาวน์โหลด Artifact ชื่อ `BionicArmJoystick-debug-apk`
7. แตกไฟล์ Artifact จะได้ `app-debug.apk` แล้วแตะติดตั้งบน Android

หมายเหตุ: GitHub อาจต้องยืนยันอีเมล/เปิด Actions ก่อน และ Android อาจถามอนุญาตติดตั้งแอปจากแหล่งที่ไม่รู้จัก
