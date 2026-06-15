import numpy as np
data = np.load("knn_ood_v22_f16.npz")
embs = data['embs'].astype(np.float16)
labels = data['labels'].astype(np.int32)

embs.tofile("knn_embs_f16.bin")
labels.tofile("knn_labels_i32.bin")

print(f"임베딩: {embs.shape}, {embs.nbytes/1024/1024:.1f}MB")
print(f"레이블: {labels.shape}")
print(f"N={embs.shape[0]}, D={embs.shape[1]}")