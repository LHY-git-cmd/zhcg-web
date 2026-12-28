"""Browser acceptance on an isolated demo JAR. Requires Chrome, playwright, Pillow and zxing-cpp."""
import io
from pathlib import Path
from PIL import Image
from playwright.sync_api import sync_playwright
import zxingcpp


def browser_test(origin, folder, title):
    with sync_playwright() as engine:
        browser = engine.chromium.launch(channel='chrome', headless=True)
        page = browser.new_page(viewport={'width': 1440, 'height': 960})
        page.set_default_timeout(6000)
        errors = []
        page.on('pageerror', lambda error: errors.append(str(error)))
        text = lambda value: page.get_by_text(value, exact=True).first
        def click(value):
            text(value).click()
        def switch(person):
            page.locator('.account-trigger').click()
            page.locator('.account-menu button').filter(has_text=person).first.click()
            page.locator('.account-trigger:not(:disabled)').wait_for()
        def snap(name):
            page.wait_for_timeout(220)
            page.screenshot(path=folder / (name+'.png'), full_page=True, animations='disabled')
        def scan():
            canvas = page.locator('.share-panel canvas')
            image = Image.open(io.BytesIO(canvas.screenshot())).convert('RGB')
            target = zxingcpp.read_barcode(image).text
            assert target == page.locator('.share-panel a').get_attribute('href')
            return target
        row = page.locator('tbody tr').filter(has_text=title).first
        try:
            page.goto(origin)
            page.locator('nav button').filter(has_text='设施管理').click()
            click('申请设施区')
            page.get_by_label('设施区名称').fill('协作验收区')
            page.get_by_label('申请用途').fill('项目协作测试')
            click('提交申请')
            text('协作验收区').wait_for()
            switch('平台管理员')
            page.locator('nav button').filter(has_text='设施管理').click()
            click('批准申请')
            text('设施状态已更新。').wait_for()
            snap('facility-approved')
            switch('许诺')
            click('＋ 新建服务')
            page.get_by_label('服务名称').fill(title)
            page.get_by_label('服务简介').fill('两家机构各自登记活动报名信息，指定服务商协助答疑。')
            page.get_by_label('服务协议', exact=True).fill('仅限授权成员使用，演示时请填写虚构数据。')
            page.get_by_label('使用说明', exact=True).fill('请在文档登记活动安排，在消息板提问，在事项清单跟进答复。')
            for idx, name in enumerate(['服务协议.txt', '使用说明.txt']):
                page.locator('input[type=file]').nth(idx).set_input_files({'name': name, 'mimeType': 'text/plain', 'buffer': name.encode()})
                page.get_by_text(name).first.wait_for()
            page.locator('input[value=SEMI_PRIVATE]').check()
            click('保存草稿')
            row.get_by_text('编辑').click()
            page.get_by_text('服务协议.txt').first.wait_for()
            assert page.locator('input[value=provider]').is_checked()
            snap('02-draft')
            click('取消')
            row.get_by_text('提交审核').click()
            text('提交审核成功。').wait_for()
            switch('平台管理员')
            row.get_by_text('审核', exact=True).click()
            page.get_by_label('审核意见').fill('请注明活动结束后的资料处理方式。')
            snap('03-review')
            click('驳回')
            text('审核驳回成功。').wait_for()
            switch('许诺')
            row.get_by_text('编辑').click()
            page.get_by_label('使用说明', exact=True).fill('活动结束后由负责人核对资料，按课程要求清理测试数据。')
            click('保存草稿')
            row.get_by_text('提交审核').click()
            text('提交审核成功。').wait_for()
            switch('平台管理员')
            row.get_by_text('审核', exact=True).click()
            click('通过并上架')
            text('审核通过并上架成功。').wait_for()
            switch('林晓')
            snap('03-catalog')
            page.locator('.service-card').filter(has_text=title).first.get_by_text('查看服务').click()
            service_link = scan()
            assert '/#/catalog/' in service_link
            snap('06-service')
            click('← 返回服务商城')
            page.locator('.service-card').first.wait_for()
            page.goto(service_link)
            page.locator('.order-card').wait_for()
            page.get_by_label('客户设施区').select_option(label='协作验收区')
            page.get_by_label('许诺的协作权限').select_option('EDITOR')
            click('下一步，确认配置')
            page.locator('.order-card input[type=checkbox]').check()
            page.locator('.order-card').get_by_text('协作验收区', exact=True).wait_for()
            page.locator('.order-card').get_by_text('可编辑', exact=True).wait_for()
            snap('opening-confirm')
            click('确认开通')
            click('设施与说明')
            snap('05-band')
            with page.expect_download() as downloaded:
                page.get_by_text('↓ 协议').click()
            assert downloaded.value.path().read_bytes() == '服务协议.txt'.encode()
            click('成员与角色')
            page.locator('.invite select').first.select_option('customer-staff')
            page.locator('.invite select').last.select_option('EDITOR')
            click('添加成员')
            page.get_by_label('陈禾的角色').wait_for()
            page.get_by_label('许诺的协作权限').select_option('NONE')
            text('服务商权限已撤销').wait_for()
            snap('01-access')
            click('帮区资源')
            page.locator('.resource-list button').filter(has_text='事项清单').click()
            page.get_by_label('新事项').fill('准备验收')
            page.get_by_role('combobox', name='负责人').select_option('customer-staff')
            page.get_by_label('截止日期').fill('2027-01-03')
            page.get_by_label('优先级').select_option('HIGH')
            click('添加事项')
            text('高优先级').wait_for()
            click('调整事项')
            page.locator('article select').first.select_option('customer-a')
            page.locator('article select').last.select_option('LOW')
            click('保存调整')
            text('低优先级').wait_for()
            page.locator('article .task-meta').get_by_text('林晓', exact=True).wait_for()
            snap('tasks')
            click('分享与记录')
            space_link = scan()
            assert '/#/spaces/' in space_link
            snap('06-space')
            visitor = browser.new_page()
            visitor.set_default_timeout(6000)
            visitor.goto(space_link)
            visitor.get_by_role('button', name='陈禾', exact=False).click()
            visitor.locator('.space-banner').wait_for()
            click('帮区资源')
            for editor, content in [(page, '负责人草稿'), (visitor, '成员已提交')]:
                editor.locator('.resource-list button').filter(has_text='使用文档').click()
                editor.get_by_label('文档正文').fill(content)
            visitor.get_by_text('保存文档', exact=True).click()
            visitor.get_by_text('文档已保存', exact=True).wait_for()
            click('保存文档')
            text('成员已提交').wait_for()
            assert page.get_by_label('文档正文').input_value() == '负责人草稿'
            snap('document-conflict')
            click('已核对，保留我的草稿')
            page.get_by_label('文档正文').fill('已合并双方修改')
            click('保存文档')
            text('文档已保存').wait_for()
            click('成员与角色')
            click('移除')
            text('成员已移除').wait_for()
            visitor.goto(space_link)
            visitor.get_by_text('当前账号无权进入此空间', exact=True).wait_for()
            assert visitor.locator('.space-banner').count() == 0
            visitor.screenshot(path=folder/'01-revoked.png')
            switch('周宁')
            page.locator('.service-card').filter(has_text=title).first.get_by_text('查看服务').click()
            click('下一步，确认配置')
            page.locator('.order-card input[type=checkbox]').check()
            click('确认开通')
            page.locator('.space-banner').wait_for()
            switch('许诺')
            row.get_by_text('详情').click()
            page.locator('details').first.locator('summary').click()
            snap('04-management')
            assert len(page.locator('details').all()) == 2
            assert not errors, errors
            return dict(service=service_link, space=space_link, authorized=True, revoked='denied')
        except Exception:
            snap('failure')
            print(page.locator('body').inner_text()[-500:], errors)
            raise
        finally:
            browser.close()


if __name__ == '__main__':
    import sys
    folder = Path(sys.argv[2])
    folder.mkdir(parents=True, exist_ok=True)
    print(browser_test(sys.argv[1], folder, '校园活动报名与答疑'))
