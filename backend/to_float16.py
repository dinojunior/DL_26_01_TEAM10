# to_float16.py
from onnxconverter_common import float16
import onnx, os

print("float16 변환 중...")
model = onnx.load("koelectra_v22_inline.onnx")
fp16 = float16.convert_float_to_float16(model)
onnx.save(fp16, "koelectra_v22_fp16.onnx")
size = os.path.getsize("koelectra_v22_fp16.onnx") / 1024 / 1024
print(f"완료: {size:.1f}MB")