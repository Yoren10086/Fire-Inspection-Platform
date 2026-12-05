import assert from 'node:assert/strict';
import { join } from 'node:path';

async function focusAppearance(field) {
  await field.focus();
  return field.evaluate(input => {
    const style = getComputedStyle(input);
    return [style.borderTopColor, style.outlineStyle, style.outlineWidth, style.outlineColor, style.outlineOffset];
  });
}

export async function verifyAccountNotices(browser, base, project, evidence) {
  const member = await browser.newContext({ viewport: { width: 1365, height: 900 } });
  const manager = await browser.newContext({ viewport: { width: 1440, height: 900 } });
  try {
    const signup = await member.newPage();
    const admin = await manager.newPage();
    signup.setDefaultTimeout(8000);
    admin.setDefaultTimeout(8000);
    const navigation = page => page.getByRole('navigation', { name: '主导航' });
    const checkGuestNavigation = async page => {
      await navigation(page).getByRole('link', { name: '首页', exact: true }).waitFor();
      assert.equal(await navigation(page).getByRole('link').count(), 1);
      assert.equal(await page.locator('main .page-banner').count(), 0);
      assert.equal(await page.locator('#header').evaluate(header => getComputedStyle(header).borderTopWidth), '0px');
    };
    const checkAccountFooter = page => page.getByRole('contentinfo').getByRole('link', { name: '返回首页' }).waitFor();

    await signup.goto(base + '#/login');
    await signup.getByRole('heading', { name: '登录', exact: true }).waitFor();
    await checkGuestNavigation(signup);
    await checkAccountFooter(signup);
    const loginFocus = await focusAppearance(signup.getByLabel('用户名或工作邮箱'));
    await signup.screenshot({ path: join(evidence, 'login-desktop.png') });
    const card = await signup.locator('.account-card').boundingBox();
    const header = await signup.locator('#header').boundingBox();
    assert.equal(Math.round(card.width), 496);
    assert(Math.abs(card.y - (header.y + header.height) - 126) <= 5);
    await signup.getByRole('button', { name: '忘记密码？' }).click();
    await signup.getByText(/联系本单位消防安全管理人/).waitFor();
    await signup.getByRole('link', { name: '注册账号' }).click();
    await signup.getByRole('heading', { name: '注册', exact: true }).waitFor();
    await signup.setViewportSize({ width: 390, height: 844 });
    await checkGuestNavigation(signup);
    await checkAccountFooter(signup);
    const registrationFocus = await focusAppearance(signup.getByLabel('工作邮箱', { exact: true }));
    await signup.screenshot({ path: join(evidence, 'register-mobile.png'), fullPage: true });
    assert(await signup.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
    await signup.getByLabel('姓名').fill('验收员工');
    await signup.getByLabel('用户名').fill('notice.reader');
    await signup.getByLabel('工作邮箱', { exact: true }).fill('reader@example.test');
    await signup.getByLabel('密码 *', { exact: true }).fill('Example-2026');
    await signup.getByLabel('确认密码').fill('Example-2026');
    await signup.getByRole('button', { name: '注册', exact: true }).click();
    await signup.getByText(/注册成功/).waitFor();
    await signup.getByLabel('用户名或工作邮箱').fill('READER@example.test');
    await signup.getByLabel('密码 *', { exact: true }).fill('Example-2026');
    await signup.getByLabel('记住我').check();
    await signup.getByRole('button', { name: '登录', exact: true }).click();
    await signup.getByRole('heading', { name: '开展消防安全自查' }).waitFor();
    const reader = await member.newPage();
    reader.setDefaultTimeout(8000);
    await reader.goto(base + '#/notices');
    await reader.getByRole('link', { name: '查看通告：冬季消防自查安排' }).waitFor();
    assert.equal(await reader.getByRole('link', { name: '通告管理' }).count(), 0);
    await reader.goto(base + '#/manage/notices');
    await reader.getByText('仅消防安全管理人可以管理通告。').waitFor();
    assert.equal((await reader.request.get(base + 'api/manage/notices')).status(), 403);

    await admin.goto(base);
    await admin.locator('.account-link').filter({ hasText: '周宁' }).click();
    await admin.getByRole('heading', { name: '我的账号' }).waitFor();
    await navigation(admin).getByRole('link', { name: '基础配置' }).waitFor();
    assert.equal(await admin.locator('main .page-banner').count(), 0);
    await admin.screenshot({ path: join(evidence, 'account-switch-desktop.png') });
    await navigation(admin).getByRole('link', { name: '首页', exact: true }).click();
    await admin.getByRole('link', { name: '查看全部通告' }).click();
    await admin.getByRole('link', { name: '通告管理' }).click();
    await admin.getByRole('link', { name: '新建通告' }).click();
    const regularFocus = await focusAppearance(admin.getByLabel('通告标题'));
    assert.deepEqual(loginFocus, regularFocus);
    assert.deepEqual(registrationFocus, regularFocus);
    const title = '消防设施复测安排';
    const body = '周五对教学楼消防设施进行复测。\n请携带检查清单。';
    await admin.getByLabel('通告标题').fill(title);
    await admin.getByLabel('通告正文').fill(body);
    await admin.getByLabel('通告图片').setInputFiles([
      join(project, 'web/public/samples/lighting.webp'),
      join(project, 'web/public/samples/door.webp'),
    ]);
    await admin.getByRole('button', { name: '移除 door.webp' }).waitFor();
    await admin.getByRole('button', { name: '保存草稿' }).click();
    const row = admin.getByRole('link', { name: title });
    await row.waitFor();
    const editPath = await row.getAttribute('href');
    const id = editPath.split('/').at(-1);
    assert.equal((await reader.request.get(base + 'api/notices/' + id)).status(), 404);
    await row.click();
    const imageUrl = await admin.getByRole('img', { name: 'lighting.webp' }).getAttribute('src');
    assert.equal((await reader.request.get(new URL(imageUrl, base).href)).status(), 404);
    await admin.getByRole('button', { name: '发布通告' }).click();
    await row.waitFor();

    await reader.goto(base);
    await reader.getByRole('link', { name: '查看通告：' + title }).click();
    await reader.getByRole('heading', { name: title }).waitFor();
    const article = reader.locator('article.notice-article');
    assert.equal(await article.locator('.notice-copy').textContent(), body);
    await reader.getByRole('button', { name: '预览 lighting.webp' }).click();
    const preview = reader.getByRole('dialog', { name: '照片预览' });
    const close = preview.getByRole('button', { name: '关闭' });
    await close.waitFor();
    assert.equal(await close.locator('svg').count(), 1);
    assert((await preview.getByRole('heading').boundingBox()).y < (await preview.getByRole('img').boundingBox()).y);
    assert.equal(await preview.evaluate(dialog => getComputedStyle(dialog).borderRadius), '16px');
    await reader.screenshot({ path: join(evidence, 'notice-photo-preview.png') });
    await close.click();
    await preview.waitFor({ state: 'hidden' });
    await reader.screenshot({ path: join(evidence, 'published-notice.png') });

    await row.click();
    await admin.getByRole('button', { name: '撤回并保存草稿' }).click();
    await row.waitFor();
    await reader.reload();
    await reader.getByText('通告不存在。').waitFor();
    assert.equal((await reader.request.get(new URL(imageUrl, base).href)).status(), 404);
    await row.click();
    admin.once('dialog', dialog => dialog.accept());
    await admin.getByRole('button', { name: '删除通告' }).click();
    await admin.getByText('已删除通告。').waitFor();
    assert.equal(await row.count(), 0);
    await admin.locator('.account-link').click();
    await admin.getByRole('button', { name: '退出当前账号' }).click();
    await admin.getByRole('heading', { name: '登录', exact: true }).waitFor();
    await checkGuestNavigation(admin);
    await navigation(admin).getByRole('link', { name: '首页', exact: true }).click();
    await admin.getByRole('heading', { name: '开展消防安全自查' }).waitFor();
    await checkGuestNavigation(admin);
    assert.equal(await admin.getByRole('link', { name: '查看全部通告' }).count(), 0);
    await admin.screenshot({ path: join(evidence, 'guest-home-desktop.png') });
    await admin.goto(base + '#/tasks/JC-001');
    await admin.getByRole('heading', { name: '登录', exact: true }).waitFor();
    await checkGuestNavigation(admin);
    return { status: 'PASS', registration: 'pending', notice: id, checks: ['login layout', 'account switch layout', 'header without top border', 'shared field focus', 'login and registration footer', 'guest-only home navigation', 'protected route login', 'remember me', 'draft ACL', 'publish', 'photo preview', 'withdraw', 'delete'] };
  } finally {
    await member.close();
    await manager.close();
  }
}
