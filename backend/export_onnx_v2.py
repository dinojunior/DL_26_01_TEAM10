# export_onnx_v2.py (임베딩 출력 추가)
import torch
import torch.nn as nn
from transformers import AutoTokenizer, AutoModelForSequenceClassification

tokenizer = AutoTokenizer.from_pretrained("tokenizer")
model = AutoModelForSequenceClassification.from_pretrained("model")
model.eval()

# logits + CLS 임베딩 둘 다 출력하는 래퍼
class WrappedModel(nn.Module):
    def __init__(self, m):
        super().__init__()
        self.m = m
    def forward(self, input_ids, attention_mask, token_type_ids):
        out = self.m(input_ids=input_ids, attention_mask=attention_mask,
                     token_type_ids=token_type_ids, output_hidden_states=True)
        logits = out.logits
        cls_emb = out.hidden_states[-1][:, 0, :]   # CLS 임베딩
        return logits, cls_emb

wrapped = WrappedModel(model)
wrapped.eval()

dummy = tokenizer("호우경보 발효", return_tensors="pt",
                  max_length=96, padding="max_length", truncation=True)

torch.onnx.export(
    wrapped,
    (dummy["input_ids"], dummy["attention_mask"], dummy["token_type_ids"]),
    "koelectra_v22_emb.onnx",
    input_names=["input_ids", "attention_mask", "token_type_ids"],
    output_names=["logits", "cls_embedding"],
    dynamic_axes={
        "input_ids": {0: "batch"},
        "attention_mask": {0: "batch"},
        "token_type_ids": {0: "batch"},
        "logits": {0: "batch"},
        "cls_embedding": {0: "batch"},
    },
    opset_version=18,
)
print("ONNX 변환 완료: koelectra_v22_emb.onnx (logits + cls_embedding)")

# 검증
import onnxruntime as ort
import numpy as np
sess = ort.InferenceSession("koelectra_v22_emb.onnx")
out = sess.run(None, {
    "input_ids": dummy["input_ids"].numpy(),
    "attention_mask": dummy["attention_mask"].numpy(),
    "token_type_ids": dummy["token_type_ids"].numpy(),
})
print("logits shape:", out[0].shape)        # (1, 5)
print("cls_embedding shape:", out[1].shape)  # (1, 768)