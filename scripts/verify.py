"""Run against an isolated local instance. Creates synthetic verification records."""

import argparse
import http.cookiejar
import json
import uuid
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import HTTPCookieProcessor, Request, build_opener


class Client:
    def __init__(self, origin, account=None):
        self.origin = origin
        self.http = build_opener(HTTPCookieProcessor(http.cookiejar.CookieJar()))
        if account:
            self.call("/session", "POST", {"accountId": account})

    def call(self, path, method="GET", body=None, expected=200):
        payload = None if body is None else json.dumps(body).encode()
        return self.call_raw(path, method, payload, expected)

    def call_raw(self, path, method, payload, expected):
        request = Request(self.origin + "/api" + path, payload, method=method, headers={
            "X-Local-Platform": "1",
            "Content-Type": "application/json",
        })
        try:
            with self.http.open(request, timeout=8) as response:
                status, content = response.status, response.read()
        except HTTPError as error:
            status, content = error.code, error.read()
        assert status == expected, (method, path, expected, status, content.decode())
        if not content:
            return None
        result = json.loads(content)
        assert result["code"] == (0 if status < 400 else status), result
        return result["data"] if status < 400 else result


def template(name, mode):
    return {
        "name": name, "description": "本地流程验收", "category": "项目协作", "mode": mode,
        "facilityId": "vendor-main", "protocol": "本地测试协议", "instructions": "本地测试用法",
        "editorMayWrite": True, "providerMayWrite": True,
        "resources": [
            {"type": "DOCUMENT", "name": "只读指南", "content": "公共说明", "shared": True},
            {"type": "DOCUMENT", "name": "项目文档", "content": "初始正文", "shared": False},
            {"type": "BOARD", "name": "进度消息", "content": "", "shared": False},
            {"type": "TOOL", "name": "事项工具", "content": "", "shared": False},
        ],
    }


def status(client, service, action, note="", expected=200):
    return client.call(f"/workbench/{service}/status", "POST", {"action": action, "note": note}, expected)


def resource(client, space, item, operation, value="", entry=None, expected=200, version=1, task=None):
    return client.call(f"/spaces/{space}/resources/{item}", "PATCH", {
        "operation": operation, "value": value, "entryId": entry, "version": version, "task": task,
    }, expected)


def listed(client, name):
    return client.call("/catalog?" + urlencode({"search": name}))


def open_space(client, service, facility="north-main", accepted=True, expected=200, version=1, permissions=None):
    return client.call(f"/catalog/{service}/spaces", "POST", {
        "name": "验收独立空间", "facilityId": facility, "accepted": accepted,
        "version": version, "permissions": permissions or {},
    }, expected)


def verify(origin):
    anonymous = Client(origin)
    vendor = Client(origin, "provider")
    admin = Client(origin, "admin")
    north = Client(origin, "customer-a")
    south = Client(origin, "customer-b")
    staff = Client(origin, "customer-staff")
    anonymous.call("/spaces", expected=401)
    north.call("/workbench", expected=403)
    invalid_mode = anonymous.call("/catalog?mode=UNKNOWN", expected=400)
    assert "mode" in invalid_mode["message"]
    assert anonymous.call_raw("/session", "POST", b"{", 400)["message"]
    print("PASS: invalid enum and malformed JSON use the API error envelope")

    suffix = uuid.uuid4().hex[:7]
    created = {}
    for mode in ("SHARED", "SEMI_PRIVATE", "PRIVATE"):
        name = f"验收 {mode} {suffix}"
        draft = template(name, mode)
        service = vendor.call("/workbench", "POST", draft, 201)["id"]
        assert not listed(north, name)
        assert status(vendor, service, "SUBMIT")["status"] == "PENDING"
        status(vendor, service, "APPROVE", expected=403)
        open_space(north, service, expected=409)
        if mode == "SHARED":
            status(admin, service, "REJECT", expected=400)
            assert status(admin, service, "REJECT", "补充使用说明")["status"] == "REJECTED"
            assert not listed(north, name)
            draft["instructions"] = "已按审核意见补充使用说明"
            vendor.call(f"/workbench/{service}", "PUT", draft)
            status(vendor, service, "SUBMIT")
        assert status(admin, service, "APPROVE")["status"] == "PUBLISHED"
        assert listed(north, name)[0]["id"] == service
        filtered = north.call("/catalog?" + urlencode({"search": name.lower(), "mode": mode}))
        assert [item["id"] for item in filtered] == [service]
        assert not north.call("/catalog?" + urlencode({
            "search": name, "mode": "PRIVATE" if mode == "SHARED" else "SHARED",
        }))
        version = filtered[0]["version"]
        grants = {"provider": "EDITOR"} if mode == "SEMI_PRIVATE" else {}
        open_space(north, service, accepted=False, expected=400, version=version)
        if mode != "SHARED":
            open_space(north, service, facility="south-main", expected=400, version=version)
        space = open_space(north, service, version=version, permissions=grants)
        other_space = open_space(south, service, facility="south-main", version=version)
        assert open_space(north, service, version=version, permissions=grants)["id"] == space["id"]
        assert other_space["id"] != space["id"]
        assert space["facility"]["id"] == ("vendor-main" if mode == "SHARED" else "north-main")
        north.call(f"/spaces/{other_space['id']}", expected=403)
        south.call(f"/spaces/{space['id']}", expected=403)
        admin.call(f"/spaces/{space['id']}", expected=403)
        vendor.call(f"/spaces/{space['id']}", expected=200 if mode == "SEMI_PRIVATE" else 403)
        assert all(item["id"] != space["id"] for item in south.call("/spaces"))
        status(vendor, service, "PAUSE")
        assert not listed(north, name)
        north.call(f"/spaces/{space['id']}")
        status(vendor, service, "RESUME")
        created[mode] = space["id"]
    print("PASS: registration, reject and resubmit, publish, pause, resume, three modes, tenant boundaries")

    space = created["PRIVATE"]
    details = north.call(f"/spaces/{space}")
    items = {item["name"]: item["id"] for item in details["resources"]}
    resource(north, space, items["只读指南"], "EDIT", "不应保存", expected=403)
    resource(north, space, items["项目文档"], "EDIT", "验收已持久化的文档")
    resource(north, space, items["进度消息"], "ADD", "已完成资料准备")
    tool = resource(north, space, items["事项工具"], "ADD", "确认资料")
    tool = resource(north, space, items["事项工具"], "TOGGLE", entry=tool["entries"][0]["id"])
    assert tool["entries"][0]["done"]
    assert any(item["content"] == "验收已持久化的文档" for item in north.call(f"/spaces/{space}")["resources"])
    resource(south, space, items["项目文档"], "EDIT", "越权变更", expected=403)
    print("PASS: document read/write, message board, checklist state, shared-resource write protection")

    staff.call(f"/spaces/{space}", expected=403)
    north.call(f"/spaces/{space}/members/customer-b", "PUT", {"editor": True}, 403)
    member_path = f"/spaces/{space}/members/customer-staff"
    north.call(member_path, "PUT", {"editor": False}, 204)
    assert staff.call(f"/spaces/{space}")["canWrite"] is False
    resource(staff, space, items["项目文档"], "EDIT", "只读成员修改", expected=403)
    north.call(member_path, "PUT", {"editor": True}, 204)
    assert staff.call(f"/spaces/{space}")["canWrite"] is True
    for invalid in ({}, {"editor": None}, {"editor": []}):
        assert north.call(member_path, "PUT", invalid, 400)["message"]
        assert staff.call(f"/spaces/{space}")["canWrite"] is True
    resource(staff, space, items["进度消息"], "ADD", "编辑成员可以协作")
    north.call(member_path, "PUT", {"editor": False}, 204)
    assert staff.call(f"/spaces/{space}")["canWrite"] is False
    north.call(member_path, "DELETE", expected=204)
    staff.call(f"/spaces/{space}", expected=403)
    print("PASS: member invitation, explicit role changes, invalid updates and revocation")
    print(f"PERSISTENCE_SPACE={space}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--url", default="http://127.0.0.1:8767")
    parser.add_argument("--check-persistence")
    args = parser.parse_args()
    if args.check_persistence:
        account = Client(args.url, "customer-a")
        data = account.call(f"/spaces/{args.check_persistence}")
        assert any(item["content"] == "验收已持久化的文档" for item in data["resources"])
        print("PASS: space and edited document survived restart")
    else:
        verify(args.url)
