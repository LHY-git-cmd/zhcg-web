"""Run three full local rounds on fresh SQLite databases. Run at the repository root after packaging.
Requires JDK 17, Python 3, Chrome and the test-only packages in browser_test.py. Never uses data/platform.db.
"""
import argparse
import base64
from datetime import datetime
import hashlib
import json
from pathlib import Path
import re
import subprocess
import time
from urllib.error import HTTPError
from urllib.request import Request
from uuid import uuid4

from browser_test import browser_test
from verify import Client, template, status, open_space, resource, listed

JAR = Path('target/service-spaces-1.0.0.jar')


def stamp():
    return datetime.now().astimezone().isoformat(timespec='milliseconds')


class Probe(Client):
    def __init__(self, origin, account, log):
        self.actor = account
        self.log = log
        super().__init__(origin, account)

    def call_raw(self, path, method, payload, expected):
        req = Request(self.origin + '/api' + path, payload, method=method,
                      headers={'X-Local-Platform': '1', 'Content-Type': 'application/json'})
        start = time.perf_counter_ns()
        try:
            with self.http.open(req, timeout=10) as response:
                code, body = response.status, response.read()
        except HTTPError as error:
            code, body = error.code, error.read()
        ms = round((time.perf_counter_ns() - start) / 1e6, 3)
        result = None if code == 204 or ('/files/' in path and code == 200) else json.loads(body)
        record = dict(at=stamp(), actor=self.actor, method=method, path=path, expected=expected, actual=code, ms=ms)
        if code >= 400:
            record['reason'] = result.get('message')
        self.log.append(record)
        assert expected == code, record
        if result is None:
            return body
        assert result['code'] == (code if code >= 400 else 0)
        return result['data'] if code < 400 else result


def upload(purpose):
    return dict(purpose=purpose, name=purpose+'.txt', bytes=base64.b64encode(purpose.encode()).decode())


def exercise(origin, log, number):
    v, admin, a, b, staff, peer, other, anon = [Probe(origin, actor, log) for actor in
        ('provider', 'admin', 'customer-a', 'customer-b', 'customer-staff', 'provider-team', 'provider-other', None)]
    for client, org, role in [(v, 'vendor', 'PROVIDER'), (admin, 'platform', 'ADMIN'),
                              (a, 'north', 'CUSTOMER'), (b, 'south', 'CUSTOMER')]:
        actor = client.call('/session')['current']
        assert actor['org'] == org and actor['role'] == role and actor['bandId']
    cases = []
    def deny(label, operation):
        index = len(log)
        operation()
        assert len(log) == index + 1 and log[-1]['actual'] in (401, 403, 404)
        cases.append(label)
        log[-1].update(case=f'D{len(cases):02}', check=label)
    deny('未登录读取空间', lambda: anon.call('/spaces', expected=401))
    deny('客户进入工作台', lambda: a.call('/workbench', expected=403))
    suffix = uuid4().hex[:6]
    def row(sid):
        return next(r for r in v.call('/workbench') if r['service']['id'] == sid)
    samples = []
    for mode in ('SHARED', 'SEMI_PRIVATE', 'PRIVATE'):
        name = f'第{number}轮 {mode} {suffix}'
        draft = template(name, mode)
        draft.update(files=[upload('PROTOCOL'), upload('INSTRUCTIONS')], collaborators=['provider'] if mode == 'SEMI_PRIVATE' else [])
        v.call('/workbench', 'POST', dict(draft, protocol=' '), 400)
        service = v.call('/workbench', 'POST', draft, 201)
        sid = service['id']
        saved = row(sid)['service']['template']
        assert saved['resources'] == draft['resources'] and saved['collaborators'] == draft['collaborators']
        assert len(saved['files']) == 2 and all(f['bytes'] is None for f in saved['files'])
        assert v.call(f'/workbench/{sid}/files/PROTOCOL') == b'PROTOCOL'
        status(v, sid, 'SUBMIT')
        assert any(x['service']['id'] == sid and x['service']['status']=='PENDING' for x in admin.call('/workbench'))
        assert not listed(a, name)
        open_space(a, sid, expected=409)
        if mode == 'SHARED':
            deny('客户审批', lambda: status(a, sid, 'APPROVE', expected=403))
            deny('服务商自审', lambda: status(v, sid, 'APPROVE', expected=403))
            deny('其他服务商撤回', lambda: status(other, sid, 'WITHDRAW', expected=403))
            deny('其他服务商读附件', lambda: other.call(f'/workbench/{sid}/files/PROTOCOL', expected=403))
            deny('客户读取审核附件', lambda: a.call(f'/workbench/{sid}/files/INSTRUCTIONS', expected=403))
        status(admin, sid, 'REJECT', ' ', 400)
        status(admin, sid, 'REJECT', '请补充说明')
        assert not listed(a, name)
        saved['instructions'] = '已补充说明'
        assert v.call('/workbench/'+sid, 'PUT', saved)['version'] == 2
        status(v, sid, 'SUBMIT')
        status(admin, sid, 'APPROVE')
        assert listed(b, name)[0]['id'] == sid
        open_space(a, sid, accepted=False, expected=400, version=2)
        if mode != 'SHARED':
            open_space(a, sid, facility='south-main', expected=400, version=2)
            assert row(sid)['spaceCount'] == 0
        open_space(a, sid, expected=409, version=1)
        grants = {'provider': 'EDITOR'} if mode == 'SEMI_PRIVATE' else {}
        first = open_space(a, sid, version=2, permissions=grants)
        second = open_space(b, sid, 'south-main', version=2)
        assert open_space(a, sid, version=2, permissions=grants)['id'] == first['id'] != second['id']
        assert first['band']['id'] != second['band']['id']
        for space, org in ((first, 'north'), (second, 'south')):
            assert space['band']['org'] == space['org'] == org
            assert space['facility']['org'] == ('vendor' if mode == 'SHARED' else org)
        path, south = '/spaces/'+first['id'], '/spaces/'+second['id']
        if mode == 'SEMI_PRIVATE':
            assert v.call(path)['canWrite']
            v.call(south, expected=403)
            a.call(path+'/providers/provider', 'PUT', {'permission':'READER'}, 204)
            assert not v.call(path)['canWrite']
            a.call(path+'/providers/provider', 'PUT', {'permission':'NONE'}, 204)
            v.call(path, expected=403)
            v.call(path+'/files/INSTRUCTIONS', expected=403)
            resource(v, first['id'], first['id'], 'ADD', '拒绝', expected=403)
            deny('未指定的同服务商协作者', lambda: peer.call(path, expected=403))
            deny('其他服务商访问半私有', lambda: other.call(path, expected=403))
        else:
            deny(mode+' 服务商进入', lambda: v.call(path, expected=403))
        view = a.call(path+'/visits', 'POST')
        assert a.call(path+'/files/INSTRUCTIONS') == b'INSTRUCTIONS'
        unchanged = b.call(south)
        if mode == 'PRIVATE':
            deny('甲读乙空间', lambda: a.call(south, expected=403))
            deny('乙读甲空间', lambda: b.call(path, expected=403))
            deny('管理员进入私有空间', lambda: admin.call(path, expected=403))
            deny('跨机构授权', lambda: a.call(path+'/members/customer-b', 'PUT', {'editor': True}, 403))
            deny('跨机构停用', lambda: b.call(path+'/state', 'PUT', {'state':'PAUSED'}, 403))
            deny('跨机构删除', lambda: b.call(path, 'DELETE', expected=403))
            deny('跨机构下载空间附件', lambda: b.call(path+'/files/PROTOCOL', expected=403))
        _, doc, board, tool = [r['id'] for r in view['resources']]
        resource(a, first['id'], doc, 'EDIT', '甲的文档')
        resource(a, first['id'], doc, 'EDIT', '冲突草稿', expected=409)
        resource(a, first['id'], doc, 'EDIT', '缺失版本', expected=400, version=None)
        resource(a, first['id'], board, 'ADD', '甲的消息')
        task = resource(a, first['id'], tool, 'ADD', '完成验收')
        assert resource(a, first['id'], tool, 'TOGGLE', entry=task['entries'][0]['id'])['entries'][0]['done']
        member = path+'/members/customer-staff'
        a.call(member, 'PUT', {'editor':True}, 204)
        assert staff.call(path+'/visits', 'POST')['canWrite']
        a.call(member, 'PUT', {'editor':False}, 204)
        assert not staff.call(path)['canWrite']
        resource(staff, first['id'], doc, 'EDIT', '拒绝', expected=403)
        a.call(member, 'DELETE', expected=204)
        staff.call(path+'/visits', 'POST', expected=403)
        staff.call(path+'/files/PROTOCOL', expected=403)
        work = row(sid)
        assert work['spaceCount'] == work['visits'] == 2
        assert sum(len(i['visits']) for i in work['instances']) == 2
        changes = [e for e in work['events'] if e['target'] == 'customer-staff']
        assert [(e['before'],e['after']) for e in changes] == [('READER','NONE'),('EDITOR','READER'),('NONE','EDITOR')]
        assert all(e['actor'] and e['at'] for e in changes)
        assert unchanged == b.call(south)
        samples.append(dict(service=sid, mode=mode, north=first['id'], south=second['id'],
                            bands=[first['band'], second['band']], facilities=[first['facility']['id'], second['facility']['id']],
                            visits=work['visits'], permissions=changes))
    current = v.call('/workbench', 'POST', template('停用专用'+suffix, 'SHARED'), 201)['id']
    status(v, current, 'SUBMIT')
    status(admin, current, 'APPROVE')
    old = open_space(a, current)['id']
    status(v, current, 'PAUSE')
    open_space(b, current, 'south-main', expected=409)
    a.call('/spaces/'+old)
    status(v, current, 'RESUME')
    open_space(b, current, 'south-main')
    status(v, sid, 'PAUSE')
    saved['resources'][1]['content'] = '新版文档'
    assert v.call('/workbench/'+sid, 'PUT', saved)['version'] == 3
    status(v, sid, 'SUBMIT')
    status(admin, sid, 'APPROVE')
    assert a.call(path)['space']['version'] == 2
    a.call(path+'/state', 'PUT', {'state':'PAUSED'})
    a.call(path, expected=403)
    assert b.call(south) == unchanged
    a.call(path+'/state', 'PUT', {'state':'ACTIVE'})
    assert a.call(path)['resources'][1]['content'] == '甲的文档'
    a.call(path, 'DELETE')
    a.call(path, expected=404)
    a.call(path+'/files/PROTOCOL', expected=404)
    assert b.call(south) == unchanged and row(sid)['spaceCount'] == 1
    new = open_space(a, sid, version=3)
    assert new['version'] == 3 and new['id'] != first['id']
    assert a.call('/spaces/'+new['id'])['resources'][1]['content'] == '新版文档'
    assert len(cases) == 18, cases
    return samples


def benchmark(origin, log):
    provider, admin, customer = [Probe(origin, name, log) for name in ['provider','admin','customer-a']]
    result = []
    for i in range(10):
        key = provider.call('/workbench','POST',template(f'耗时样本 {i+1}', 'PRIVATE'), 201)['id']
        status(provider, key, 'SUBMIT')
        status(admin, key, 'APPROVE')
        space = open_space(customer, key)
        result.append(dict(sample=i+1, service=key, space=space['id'], ms=log[-1]['ms'], at=log[-1]['at']))
    return result


def run(out, port, jar):
    out.mkdir(parents=True, exist_ok=False)
    digest = hashlib.sha256(jar.read_bytes()).hexdigest()
    origin = f'http://127.0.0.1:{port}'
    results = []
    for n in range(1, 4):
        folder = out / f'round-{n}'
        folder.mkdir()
        data = Path('target') / f'accept-{uuid4().hex}.db'
        raw = data.with_suffix('.log')
        log = []
        start = stamp()
        assert hashlib.sha256(jar.read_bytes()).hexdigest() == digest
        with raw.open('wb') as output:
            proc = subprocess.Popen(['java','-jar',str(jar),f'--server.port={port}',f'--platform.data-path={data}'],
                                    stdout=output, stderr=subprocess.STDOUT)
            try:
                for _ in range(120):
                    if proc.poll() is not None:
                        raise RuntimeError(raw.read_text(errors='replace')[-1500:])
                    if 'Started LocalPlatform' in raw.read_text(errors='replace'):
                        break
                    time.sleep(.5)
                else:
                    raise TimeoutError('JAR start timed out')
                ui = browser_test(origin, folder, '校园活动报名与答疑')
                samples = exercise(origin, log, n)
                if n == 3:
                    times = benchmark(origin, log)
                results.append(dict(round=n, start=start, end=stamp(), browser=ui, samples=samples,
                                    requests=len(log), expected=sum(x['expected']==x['actual'] for x in log),
                                    rejected=sum('case' in x for x in log)))
                print(f'Round {n}: PASS, {len(log)} HTTP checks, 18 denials, QR and browser verified', flush=True)
            finally:
                proc.terminate()
                proc.wait(timeout=15)
                (folder/'requests.jsonl').write_text(''.join(json.dumps(x,ensure_ascii=False)+'\n' for x in log), encoding='utf8')
                lines = [re.sub(r' with PID .*', '', line) for line in raw.read_text(errors='replace').splitlines()
                         if any(key in line for key in ('Starting LocalPlatform', 'Tomcat started','Started LocalPlatform','ERROR','WARN'))]
                (folder/'startup.log').write_text('\n'.join(lines)+'\n',encoding='utf8')
    report = dict(jar_sha256=digest, url=origin, rounds=results, timings=times,
                  p95_ms=sorted(x['ms'] for x in times)[9])
    (out/'report.json').write_text(json.dumps(report,indent=2,ensure_ascii=False),encoding='utf8')
    print('P95 (ms)',report['p95_ms'])
    assert report['p95_ms'] <= 3000


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--out',type=Path,required=True, help='New directory for evidence')
    parser.add_argument('--port',type=int,default=8766)
    parser.add_argument('--jar', type=Path, default=JAR, help='Built application JAR to verify')
    args = parser.parse_args()
    run(args.out, args.port, args.jar)
