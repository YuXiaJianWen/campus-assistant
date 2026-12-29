#!/usr/bin/env python3
"""公告发布工具：编辑 docs/announcements.json 并用 RSA-2048 私钥生成 announcements.sig。

私钥只放在 GitHub Actions Secret（ANNOUNCE_PRIVATE_KEY）或本机环境变量
ANNOUNCE_PRIVATE_KEY_FILE 指向的文件里，永远不会进入仓库。

用法：
  python3 tools/announce.py add --title "标题" --body "正文" [--level info|important|warning]
      [--pinned] [--days 7] [--link https://github.com/...] [--key /path/private.pem] [--no-sign]
  python3 tools/announce.py sign  [--key /path/private.pem]
  python3 tools/announce.py verify
  python3 tools/announce.py list

环境变量：
  ANNOUNCE_PRIVATE_KEY_FILE  私钥 PEM 路径（--key 优先）
  ANNOUNCE_PRIVATE_KEY       私钥 PEM 文本（GitHub Actions 使用）
"""
import argparse
import base64
import hashlib
import json
import os
import sys
import time
from datetime import datetime, timedelta, timezone

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
JSON_PATH = os.path.join(ROOT, "docs", "announcements.json")
SIG_PATH = os.path.join(ROOT, "docs", "announcements.sig")
PUB_PATH = os.path.join(ROOT, "docs", "announcements.pub.pem")

MAX_ITEMS = 20
MAX_TITLE = 80
MAX_BODY = 2000
MAX_ID = 48
LEVELS = ("info", "important", "warning")
ALLOWED_HOSTS = {"github.com", "www.github.com", "yuxiajianwen.github.io"}
CN_TZ = timezone(timedelta(hours=8))


# ---------- 极简 ASN.1 / RSA PKCS#1 v1.5 签名 ----------

def _read_tlv(data, pos):
    tag = data[pos]
    pos += 1
    length = data[pos]
    pos += 1
    if length & 0x80:
        n = length & 0x7F
        length = int.from_bytes(data[pos:pos + n], "big")
        pos += n
    return tag, data[pos:pos + length], pos + length


def _children(data):
    out = []
    pos = 0
    while pos < len(data):
        tag, value, pos = _read_tlv(data, pos)
        out.append((tag, value))
    return out


def _pem_body(pem):
    lines = [l.strip() for l in pem.strip().splitlines() if "-----" not in l]
    return base64.b64decode("".join(lines))


def _parse_private_key(pem):
    """解析 PKCS#8（BEGIN PRIVATE KEY）或 PKCS#1（BEGIN RSA PRIVATE KEY），返回 (n, d)。"""
    der = _pem_body(pem)
    tag, outer, _ = _read_tlv(der, 0)
    if tag != 0x30:
        raise ValueError("私钥格式错误")
    kids = _children(outer)
    if len(kids) >= 3 and kids[2][0] == 0x04 and kids[1][0] == 0x30:
        # PKCS#8: 第三个字段 OCTET STRING 里是 RSAPrivateKey
        tag, inner, _ = _read_tlv(kids[2][1], 0)
        kids = _children(inner)
    ints = [int.from_bytes(v, "big") for t, v in kids if t == 0x02]
    if len(ints) < 4:
        raise ValueError("私钥格式错误")
    _version, n, _e, d = ints[0], ints[1], ints[2], ints[3]
    return n, d


def _parse_public_key(pem):
    der = _pem_body(pem)
    tag, outer, _ = _read_tlv(der, 0)
    kids = _children(outer)
    # SubjectPublicKeyInfo: SEQUENCE { AlgorithmIdentifier, BIT STRING }
    bit = [v for t, v in kids if t == 0x03][0]
    tag, inner, _ = _read_tlv(bit[1:], 0)
    ints = [int.from_bytes(v, "big") for t, v in _children(inner) if t == 0x02]
    return ints[0], ints[1]


_SHA256_DIGEST_INFO = bytes.fromhex("3031300d060960864801650304020105000420")


def rsa_sign(content: bytes, private_pem: str) -> str:
    n, d = _parse_private_key(private_pem)
    k = (n.bit_length() + 7) // 8
    digest = hashlib.sha256(content).digest()
    t = _SHA256_DIGEST_INFO + digest
    pad_len = k - len(t) - 3
    if pad_len < 8:
        raise ValueError("RSA 密钥长度不足")
    em = b"\x00\x01" + b"\xff" * pad_len + b"\x00" + t
    sig = pow(int.from_bytes(em, "big"), d, n).to_bytes(k, "big")
    b64 = base64.b64encode(sig).decode("ascii")
    return "\n".join(b64[i:i + 64] for i in range(0, len(b64), 64)) + "\n"


def rsa_verify(content: bytes, sig_text: str, public_pem: str) -> bool:
    n, e = _parse_public_key(public_pem)
    k = (n.bit_length() + 7) // 8
    sig = base64.b64decode("".join(sig_text.split()))
    if len(sig) != k:
        return False
    em = pow(int.from_bytes(sig, "big"), e, n).to_bytes(k, "big")
    if em[0:2] != b"\x00\x01":
        return False
    idx = em.find(b"\x00", 2)
    if idx < 10:
        return False
    return em[idx + 1:] == _SHA256_DIGEST_INFO + hashlib.sha256(content).digest()


# ---------- 文档读写 ----------

def load_key(args):
    if getattr(args, "key", None):
        with open(args.key, "r", encoding="utf-8") as f:
            return f.read()
    key_file = os.environ.get("ANNOUNCE_PRIVATE_KEY_FILE")
    if key_file:
        with open(key_file, "r", encoding="utf-8") as f:
            return f.read()
    text = os.environ.get("ANNOUNCE_PRIVATE_KEY")
    if text:
        return text
    raise SystemExit("缺少私钥：请用 --key、ANNOUNCE_PRIVATE_KEY_FILE 或 ANNOUNCE_PRIVATE_KEY 提供")


def load_doc():
    if not os.path.exists(JSON_PATH):
        return {"version": 1, "updatedAt": "", "items": []}
    with open(JSON_PATH, "rb") as f:
        raw = f.read()
    doc = json.loads(raw.decode("utf-8"))
    if doc.get("version") != 1 or not isinstance(doc.get("items"), list):
        raise SystemExit("announcements.json 格式不正确")
    return doc


def dump_doc(doc):
    doc["updatedAt"] = datetime.now(CN_TZ).strftime("%Y-%m-%d %H:%M")
    text = json.dumps(doc, ensure_ascii=False, separators=(",", ":")) + "\n"
    data = text.encode("utf-8")
    if len(data) > 256 * 1024:
        raise SystemExit("公告文档超过 256KB 限制")
    if len(doc["items"]) > MAX_ITEMS:
        raise SystemExit(f"公告数量超过 {MAX_ITEMS} 条，请先清理旧公告")
    with open(JSON_PATH, "wb") as f:
        f.write(data)
    return data


def safe_link(link):
    if not link:
        return None
    text = link.strip()
    if not text.lower().startswith("https://") or len(text) > 300:
        raise SystemExit("链接只支持 https:// 且长度不超过 300")
    if any(c.isspace() for c in text) or "@" in text or "\\" in text:
        raise SystemExit("链接格式不正确")
    rest = text[len("https://"):]
    host = rest.split("/")[0].split("?")[0].split("#")[0].split(":")[0].lower()
    if host not in ALLOWED_HOSTS:
        raise SystemExit("链接域名不在白名单内（允许：%s）" % ", ".join(sorted(ALLOWED_HOSTS)))
    return text


def cmd_add(args):
    title = (args.title or "").strip()
    body = (args.body or "").strip()
    if not title or len(title) > MAX_TITLE:
        raise SystemExit(f"标题不能为空且不超过 {MAX_TITLE} 字")
    if not body or len(body) > MAX_BODY:
        raise SystemExit(f"正文不能为空且不超过 {MAX_BODY} 字")
    if args.level not in LEVELS:
        raise SystemExit("级别只能是 info / important / warning")
    link = safe_link(args.link)
    now = int(time.time() * 1000)
    if args.id:
        item_id = args.id.strip()
        if not item_id or len(item_id) > MAX_ID:
            raise SystemExit(f"id 不超过 {MAX_ID} 个字符")
    else:
        item_id = "a" + datetime.now(CN_TZ).strftime("%Y%m%d%H%M%S")
    expires_at = 0 if args.days <= 0 else now + args.days * 86400 * 1000

    doc = load_doc()
    items = [it for it in doc["items"] if it.get("id") != item_id]
    # 顺手清理已过期公告
    items = [it for it in items if not (int(it.get("expiresAt") or 0) > 0 and int(it.get("expiresAt") or 0) <= now)]
    entry = {
        "id": item_id,
        "title": title,
        "body": body,
        "time": datetime.now(CN_TZ).strftime("%Y-%m-%d %H:%M"),
        "level": args.level,
        "pinned": bool(args.pinned),
        "expiresAt": expires_at,
    }
    if link:
        entry["link"] = link
    items.insert(0, entry)
    while len(items) > MAX_ITEMS:
        # 优先移除已过期/最旧的（置顶保留）
        removable = [i for i in range(len(items) - 1, -1, -1) if not items[i].get("pinned")]
        if not removable:
            raise SystemExit("公告数量已达上限")
        items.pop(removable[0])
    doc["items"] = items
    data = dump_doc(doc)
    print(f"已写入公告 {item_id}：{title}")
    if args.no_sign:
        return
    sign_bytes(data, load_key(args))


def sign_bytes(data, private_pem):
    sig = rsa_sign(data, private_pem)
    with open(SIG_PATH, "w", encoding="utf-8", newline="\n") as f:
        f.write(sig)
    pub_pem = open(PUB_PATH, "r", encoding="utf-8").read() if os.path.exists(PUB_PATH) else None
    if pub_pem and not rsa_verify(data, sig, pub_pem):
        raise SystemExit("签名自检失败，请检查公私钥是否匹配")
    print(f"已生成签名 {os.path.relpath(SIG_PATH, ROOT)}")


def cmd_sign(args):
    with open(JSON_PATH, "rb") as f:
        data = f.read()
    sign_bytes(data, load_key(args))


def cmd_verify(_args):
    with open(JSON_PATH, "rb") as f:
        data = f.read()
    with open(SIG_PATH, "r", encoding="utf-8") as f:
        sig = f.read()
    pub_pem = open(PUB_PATH, "r", encoding="utf-8").read()
    ok = rsa_verify(data, sig, pub_pem)
    print("签名校验通过" if ok else "签名校验失败")
    sys.exit(0 if ok else 1)


def cmd_list(_args):
    doc = load_doc()
    print(f"updatedAt: {doc.get('updatedAt', '')}  共 {len(doc['items'])} 条")
    for it in doc["items"]:
        flag = "📌" if it.get("pinned") else "  "
        exp = int(it.get("expiresAt") or 0)
        exp_text = "永久" if exp == 0 else datetime.fromtimestamp(exp / 1000, CN_TZ).strftime("%Y-%m-%d %H:%M")
        print(f"{flag} [{it.get('level')}] {it.get('id')} {it.get('title')}  (到期: {exp_text})")


def main():
    parser = argparse.ArgumentParser(description="校园助手公告发布工具")
    sub = parser.add_subparsers(dest="cmd", required=True)

    p_add = sub.add_parser("add", help="新增/覆盖一条公告并签名")
    p_add.add_argument("--title", required=True)
    p_add.add_argument("--body", required=True)
    p_add.add_argument("--level", default="info", choices=LEVELS)
    p_add.add_argument("--pinned", action="store_true")
    p_add.add_argument("--days", type=int, default=7, help="有效天数，0 表示永久（默认 7 天）")
    p_add.add_argument("--link", default=None)
    p_add.add_argument("--id", default=None)
    p_add.add_argument("--key", default=None)
    p_add.add_argument("--no-sign", action="store_true")
    p_add.set_defaults(func=cmd_add)

    p_sign = sub.add_parser("sign", help="为现有 announcements.json 重新签名")
    p_sign.add_argument("--key", default=None)
    p_sign.set_defaults(func=cmd_sign)

    p_verify = sub.add_parser("verify", help="用公钥校验签名")
    p_verify.set_defaults(func=cmd_verify)

    p_list = sub.add_parser("list", help="查看当前公告")
    p_list.set_defaults(func=cmd_list)

    args = parser.parse_args()
    args.func(args)


if __name__ == "__main__":
    main()
