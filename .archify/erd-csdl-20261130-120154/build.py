import json, os
here = os.path.dirname(os.path.abspath(__file__))
DB = "desktop/src/main/java/gym/desktop/Database.java"


def t(id_, tag, row, col, attrs, lines):
    a = []
    for x in attrs:
        name, typ = x[0], x[1]
        d = {"name": name, "type": typ}
        if len(x) > 2:
            d["key"] = x[2]
            if x[2] == "fk":
                d["references"] = x[3]
        a.append(d)
    return {"id": id_, "label": id_, "tag": tag, "row": row, "col": col, "attributes": a,
            "sources": [{"path": DB, "line": lines[0], "end_line": lines[1], "label": "CREATE TABLE " + id_}]}


ID = ("id", "INTEGER tự tăng", "pk")
entities = [
    t("members", "Hội viên & thẻ", 0, 0, [
        ("ma_hv", "VARCHAR(20)", "pk"), ("ho_ten", "TEXT"), ("ngay_sinh", "TEXT"), ("sdt", "TEXT"), ("goi_tap", "TEXT"),
        ("han_goi", "TEXT"), ("public_key", "BLOB (khóa công khai RSA)"), ("created_at", "TEXT"), ("the_so", "INTEGER"),
        ("trang_thai", "VARCHAR(30)"), ("pin_admin_ver", "INTEGER")], (103, 111)),
    t("lost_cards", "Hội viên & thẻ", 1, 0, [
        ID, ("ma_hv", "VARCHAR(20)", "fk", "members.ma_hv"), ("the_so", "INTEGER"), ("public_key", "BLOB"),
        ("thoi_gian", "TEXT"), ("ly_do", "VARCHAR(30)")], (140, 146)),
    t("virtual_cards", "Hội viên & thẻ", 2, 0, [
        ("id", "VARCHAR(36)", "pk"), ("label", "VARCHAR(100)"), ("ma_hv", "VARCHAR(20)"), ("state", "INTEGER"),
        ("pin_tries", "INTEGER"), ("admin_tries", "INTEGER"), ("user_pin", "VARCHAR(16)"), ("admin_pin", "VARCHAR(16)"),
        ("info_bytes", "BLOB"), ("photo_bytes", "BLOB"), ("balance", "BIGINT"), ("tx_count", "BIGINT"),
        ("rsa_pub", "BLOB"), ("rsa_priv", "BLOB"), ("created_at", "TEXT")], (171, 186)),
    t("transactions", "Giao dịch & lượt tập", 0, 1, [
        ID, ("ma_hv", "VARCHAR(20)", "fk", "members.ma_hv"), ("loai", "TEXT"), ("so_tien", "INTEGER"),
        ("so_du_sau", "INTEGER"), ("so_giao_dich", "INTEGER"), ("noi_dung", "TEXT"), ("nonce", "BLOB (16 byte)"),
        ("chu_ky", "BLOB (chữ ký RSA)"), ("hop_le", "INTEGER"), ("thoi_gian", "TEXT"), ("the_so", "INTEGER")], (119, 131)),
    t("checkins", "Giao dịch & lượt tập", 1, 1, [
        ID, ("ma_hv", "VARCHAR(20)", "fk", "members.ma_hv"), ("the_so", "INTEGER"), ("thoi_gian", "TEXT (giờ vào)"),
        ("ra_luc", "VARCHAR(20) (giờ ra)")], (148, 153)),
    t("packages", "Cấu hình & quản trị", 0, 2, [
        ID, ("ten", "TEXT"), ("so_thang", "INTEGER"), ("gia", "INTEGER (nghìn đồng)"), ("dang_ban", "INTEGER")], (113, 117)),
    t("admins", "Cấu hình & quản trị", 1, 2, [
        ("username", "VARCHAR(50)", "pk"), ("salt", "BLOB"), ("hash", "BLOB (PBKDF2)"), ("iterations", "INTEGER"),
        ("created_at", "TEXT"), ("rec_salt", "BLOB"), ("rec_hash", "BLOB (mã khôi phục)")], (133, 138)),
    t("admin_pins", "Cấu hình & quản trị", 2, 2, [
        ("ver", "INTEGER", "pk"), ("salt", "BLOB"), ("hash", "BLOB (PBKDF2)"), ("iterations", "INTEGER"), ("created_at", "TEXT")], (164, 169)),
    t("logs", "Cấu hình & quản trị", 3, 2, [
        ID, ("thoi_gian", "TEXT"), ("admin", "TEXT"), ("ma_hv", "TEXT"), ("hanh_dong", "TEXT"), ("chi_tiet", "TEXT"),
        ("canh_bao", "INTEGER")], (155, 162)),
]
# Cột thêm sau bằng addColumnIfMissing: dẫn thêm nguồn cho bảng có cột bổ sung
extra = {"members": (188, 192), "checkins": (197, 199), "admins": (193, 194), "lost_cards": (195, 195), "transactions": (190, 190), "packages": (191, 191)}
for e in entities:
    if e["id"] in extra:
        a, b = extra[e["id"]]
        e["sources"].append({"path": DB, "line": a, "end_line": b, "label": "cột thêm sau"})

rels = [
    {"id": "tx_member", "from": "transactions", "to": "members", "label": "giao dịch của", "fromCardinality": "many", "fromOptional": True, "toCardinality": "one"},
    {"id": "ci_member", "from": "checkins", "to": "members", "label": "lượt tập của", "fromCardinality": "many", "fromOptional": True, "toCardinality": "one"},
    {"id": "lost_member", "from": "lost_cards", "to": "members", "label": "thẻ cũ của", "fromCardinality": "many", "fromOptional": True, "toCardinality": "one"},
    {"id": "vc_member", "from": "virtual_cards", "to": "members", "label": "bản sao thẻ (không FK)", "fromCardinality": "many", "fromOptional": True,
     "toCardinality": "one", "toOptional": True, "identifying": False},
]
doc = {
    "schema_version": 1,
    "diagram_type": "erd",
    "meta": {
        "title": "Cơ sở dữ liệu phòng gym",
        "locale": "vi",
        "output": ".archify/erd-csdl-20261130-120154/csdl.html",
        "quality_profile": "standard",
        "repository": {"url": "https://github.com/triqanforwork-collab/smartCard.git", "provider": "github",
                       "link_mode": "web", "revision": "78bc74b402faf90ffbf8bc80771370cdb873eb34"},
    },
    "layout": {"mode": "grid", "gapX": 80, "gapY": 36},
    "entities": entities,
    "relationships": rels,
    "cards": [
        {"dot": "rose", "title": "Không lưu bí mật của thẻ JCIDE", "items": [
            "members chỉ giữ khóa công khai RSA để nhận ra thẻ thật",
            "Mật khẩu Admin, PIN Admin chung, mã khôi phục lưu dạng băm PBKDF2 có salt",
            "virtual_cards (chế độ demo) lưu PIN và khóa dạng rõ: hạn chế của đề tài"]},
        {"dot": "emerald", "title": "Đối chiếu số dư", "items": [
            "transactions lưu nonce, chữ ký và số dư sau mỗi giao dịch đã kiểm tra",
            "the_so cho biết giao dịch thuộc thẻ thứ mấy của hội viên"]},
        {"dot": "amber", "title": "Liên kết logic", "items": [
            "logs.ma_hv và virtual_cards.ma_hv không có khóa ngoại",
            "members.goi_tap lưu tên gói, không trỏ tới packages"]},
    ],
}
json.dump(doc, open(os.path.join(here, "candidate.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=2)
print("ok")
