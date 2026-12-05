import { strict as assert } from 'node:assert';
import { readFile } from 'node:fs/promises';
import { appendFile } from 'node:fs/promises';
import { join } from 'node:path';

export async function verifyDesign(base, root, evidence) {
  const sessions = new Map();
  async function request(path, { actor, method = 'GET', body, expected = 200, useCookie = false } = {}) {
    const auth = sessions.get(actor);
    const headers = auth ? useCookie ? { cookie: auth.cookie } : { authorization: 'Bearer ' + auth.token } : {};
    const multipart = body instanceof FormData;
    if (body !== undefined && !multipart) headers['content-type'] = 'application/json';
    const response = await fetch(base + '/api' + path, {
      method, headers, body: body === undefined || multipart ? body : JSON.stringify(body),
    });
    await appendFile(join(evidence, 'api-requests.jsonl'), JSON.stringify({ actor, method, path, status: response.status, expected }) + '\n');
    const value = response.headers.get('content-type')?.includes('json') ? await response.json() : await response.arrayBuffer();
    assert.equal(response.status, expected, method + ' ' + path + ' ' + JSON.stringify(value));
    return { value, response };
  }
  const get = async (actor, path, expected = 200) => (await request(path,{ actor, expected })).value;
  const post = async (actor, path, body, expected = 200) => (await request(path,{ actor, method:'POST', body, expected })).value;
  const checklist = async (actor, id, body, expected = 200) => (await request('/tasks/'+id+'/checklist',{ actor, method:'PUT', body, expected })).value;
  const act = (actor, issue, action, body = {}, expected = 200) =>
    post(actor, '/issues/'+issue.id+'/actions/'+action,{ version: issue.version, ...body }, expected);
  const image = await readFile(join(root, 'web/public/samples/lighting.webp'));
  async function upload(actor) {
    const body = new FormData();
    body.append('file',new Blob([image],{type:'image/webp'}),'应急照明.webp');
    return (await post(actor,'/attachments',body)).id;
  }

  assert.equal((await get(undefined,'/demo/accounts')).length, 8);
  await post(undefined, '/auth/login', { account: 'U-02', password: 'invalid' }, 401);
  const passwordLogin = await post(undefined, '/auth/login', { account: 'U-02', password: '123456' });
  assert.equal(passwordLogin.account.id, 'U-02');
  sessions.set('password-session', { token: passwordLogin.token });
  assert.equal((await get('password-session', '/auth/me')).id, 'U-02');
  await post('password-session', '/auth/logout', undefined, 204);
  await get('password-session', '/auth/me', 401);
  await Promise.all(Array.from({length:8},(_,i)=>'U-0'+(i+1)).map(async actor=>{
    const { value, response } = await request('/auth/demo',{method:'POST',body:{account:actor}});
    assert.equal(value.account.id,actor);
    sessions.set(actor,{token:value.token,cookie:response.headers.get('set-cookie').split(';')[0]});
  }));
  const admin='U-01', inspector='U-02', repairer='U-03', reviewer='U-04', teachingContact='U-05', shopContact='U-06', backup='U-07', signer='U-08';
  await get(undefined,'/tasks',401);
  assert.equal((await get(admin,'/tasks')).length,3);
  assert.deepEqual((await get(admin,'/config')).places.map(({id, primary, backup}) => [id, primary, backup]), [['P-01', 'U-05', 'U-07'], ['P-02', 'U-06', 'U-07']]);
  assert.equal((await get(repairer,'/tasks')).length,0);
  await get(repairer,'/tasks/JC-001',403);
  assert.equal((await get(admin,'/issues?late=1')).length,1);
  assert.equal((await get(admin,'/issues?keyword=%E7%85%A7%E6%98%8E')).length,1);
  assert.deepEqual((await get(admin,'/stats')).map(({planned,done,open,waiting,late})=>[planned,done,open,waiting,late]),[[2,1,2,1,1],[1,0,0,0,0]]);
  assert.equal((await get(teachingContact,'/stats')).length,1);
  const seeded = await get(admin,'/issues/GD-001');
  assert.equal(seeded.source.readable,true);
  assert.equal((await get(repairer,'/issues/GD-001')).source.readable,false);
  const seededPhoto = await request('/attachments/DEMO-LIGHTING',{actor:teachingContact,useCookie:true});
  assert.ok(seededPhoto.value.byteLength > 0);
  await request('/attachments/DEMO-LIGHTING',{actor:shopContact,expected:404});

  const published = await post(admin,'/tasks',{place:'P-01',template:'M-01',inspector});
  assert.equal(published.items.length,3);
  assert.ok((await get(inspector,'/todos')).some(todo=>todo.path==='/tasks/'+published.id));
  const updated = await checklist(inspector,published.id,{ version:published.version, intent:'report:2', items:[
    {id:'1',result:'异常'}, {id:'2',result:'异常',photoIds:[await upload(inspector)]}, {id:'3',result:'不适用',reason:'临时封闭施工'},
  ]});
  await checklist(inspector,published.id,{version:published.version,intent:'submit'},409);
  await checklist(inspector,published.id,{version:updated.version,intent:'submit'},400);
  const mainReport={task:published.id,item:'2',request:'smoke-lighting',title:'备用照明异常',description:'断电后灯具未开启',priority:'普通'};
  const first = await post(inspector,'/issues',mainReport);
  const duplicate = await post(inspector,'/issues',{...mainReport,request:'smoke-lighting-replayed'});
  assert.equal(first.id,duplicate.id);
  assert.equal(first.events[0].photos.length,1);
  assert.equal((await get(repairer,'/issues/'+first.id)).source.label,'应急照明功能正常');
  const onsite = await post(inspector,'/issues',{task:published.id,item:'1',request:'smoke-aisle',title:'纸箱堆放',description:'纸箱堵住了部分疏散通道',priority:'普通',onsite:true,onsiteBy:inspector,onsiteText:'现场清理纸箱',onsitePhotoIds:[await upload(inspector)]});
  assert.equal(onsite.onsite.photos.length,1);
  const archived=await checklist(inspector,published.id,{version:updated.version,intent:'submit'});
  assert.ok(archived.submitted);
  assert.equal((await get(admin,'/issues/'+first.id)).state,'待受理');

  const year = new Date().getUTCFullYear() + 1;
  const due = year + '-12-10T09:30';
  const assigned = await act(admin,first,'assign',{assignee:repairer,reviewer,due});
  assert.equal(assigned.state,'待整改');
  assert.equal(assigned.due,year + '-12-10T01:30:00Z');
  await act(admin,first,'assign',{assignee:repairer,reviewer,due},409);
  await act(repairer,assigned,'repair',{text:'复测完成'},400);
  const repaired = await act(repairer,assigned,'repair',{text:'灯具已更换',photoIds:[await upload(repairer)]});
  await act(repairer,repaired,'review',{outcome:'通过',text:'已完成复测'},403);
  const returned = await act(reviewer,repaired,'review',{outcome:'退回',text:'缺少备用电源复测记录'});
  assert.equal(returned.id,first.id);
  assert.equal(returned.due,assigned.due);
  assert.equal(returned.assignee,repairer);
  assert.equal(returned.events.find(event=>event.action==='提交整改').photos.length,1);
  const repairedAgain = await act(repairer,returned,'repair',{text:'备用电源复测通过',photoIds:[await upload(repairer)]});
  await act(reviewer,repairedAgain,'review',{outcome:'通过',text:'复测通过',combined:true},403);
  const passed = await act(reviewer,repairedAgain,'review',{outcome:'通过',text:'复测通过'});
  assert.equal(passed.state,'待签认');
  assert.ok((await get(signer,'/todos')).some(todo=>todo.kind==='签认'&&todo.path.endsWith(first.id)));
  const signed = await act(signer,passed,'sign');
  assert.equal(signed.state,'已销项');
  assert.deepEqual(signed.events.slice(-2).map(({actor,action})=>[actor,action]),[[reviewer,'复验通过'],[signer,'签认销项']]);

  const onsiteReview = await act(admin,onsite,'assign');
  assert.equal(onsiteReview.state,'待复验');
  await act(admin,onsiteReview,'review',{outcome:'退回',text:'还需处置'},400);
  const onsiteReturned = await act(admin,onsiteReview,'review',{outcome:'退回',text:'还需处置',assignee:repairer,due});
  const onsiteFixed = await act(repairer,onsiteReturned,'repair',{text:'已复查并移除剩余堆物',photoIds:[await upload(repairer)]});
  const onsiteClosed = await act(admin,onsiteFixed,'review',{outcome:'通过',text:'通道已确认畅通',combined:true});
  assert.equal(onsiteClosed.state,'已销项');
  assert.deepEqual(onsiteClosed.events.slice(-2).map(event=>event.action),['复验通过','签认销项']);

  const emergencyBody={place:'P-02',point:'D-04',request:'smoke-emergency',description:'出口门锁住',priority:'紧急'};
  const [urgent, retry] = await Promise.all([post(inspector,'/issues',emergencyBody),post(inspector,'/issues',emergencyBody)]);
  assert.equal(urgent.id,retry.id);
  assert.deepEqual(urgent.contacts.map(contact=>contact.id),[shopContact,backup]);
  await post(inspector,'/issues',{...emergencyBody,description:'不同描述'},409);
  await get(teachingContact,'/issues/'+urgent.id,403);
  for (const actor of [shopContact,backup]) {
    assert.ok((await get(actor,'/todos')).some(todo=>todo.kind==='接报'&&todo.path.endsWith(urgent.id)));
  }
  const assignedUrgent = await act(admin,urgent,'assign',{assignee:repairer,due});
  const signedReceipt = await act(shopContact,assignedUrgent,'receive');
  assert.equal(signedReceipt.state,'待整改');
  assert.equal(signedReceipt.receipt.actor,shopContact);
  assert.ok(!(await get(backup,'/todos')).some(todo=>todo.kind==='接报'));
  await act(backup,assignedUrgent,'receive',{},409);
  const photoId = await upload(inspector);
  const supplemented = await act(inspector,signedReceipt,'supplement',{photoIds:[photoId]});
  assert.equal(supplemented.events.at(-1).photos[0].id,photoId);
  await request('/attachments/'+photoId,{actor:teachingContact,expected:404});
  assert.equal((await request('/attachments/'+photoId,{actor:shopContact})).value.byteLength,image.byteLength);
  await act(repairer,supplemented,'repair',{text:'已整改',photoIds:[await upload(repairer)]},400);
  const urgentFixed = await act(repairer,supplemented,'repair',{text:'立即解锁出口',precaution:'设置临时引导标识',photoIds:[await upload(repairer)]});
  assert.equal(urgentFixed.state,'待复验');
  assert.match(urgentFixed.events.at(-1).text,/临时引导标识/);


  const config = await get(admin, '/config');
  const original = config.templates.find((row) => row.id === 'M-01');
  const old = await get(admin, '/tasks/JC-001');
  const updateTemplate = async (body) =>
    (await request('/config/templates/M-01', { actor: admin, method: 'PUT', body })).value;
  const revised = await updateTemplate({
    ...original, name: '模板快照验证',
    items: original.items.map((item, index) => index === 0 ? { ...item, label: '修改后的检查条目' } : item),
  });
  const current = await post(admin, '/tasks', { place: 'P-01', template: revised.id, inspector });
  assert.equal(current.items[0].label, '修改后的检查条目');
  assert.deepEqual(await get(admin, '/tasks/JC-001'), old);
  await updateTemplate(original);
  await checklist(inspector, current.id, {
    version: current.version, intent: 'submit',
    items: [{ id: '1', result: '不适用' }, { id: '2', result: '不适用', reason: '正在施工' }, { id: '3', result: '正常' }],
  }, 400);
  assert.equal((await get(inspector, '/tasks/' + current.id)).items[0].result, '');
  const pending = await get(admin, '/issues/GD-002');
  const reassigned = await act(admin, pending, 'reassign', { reviewer });
  assert.equal(reassigned.reviewer, reviewer);
  await act(admin, reassigned, 'review', { outcome: '通过', text: '确认' }, 403);
  assert.equal((await act(reviewer, reassigned, 'review', { outcome: '通过', text: '新复验人确认' })).state, '待签认');
  return { status: 'PASS', task: published.id, ordinary: signed.id, onsite: onsiteClosed.id, urgent: urgentFixed.id, evidence: 'api-requests.jsonl' };
}
