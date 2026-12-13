import { useCallback, useEffect, useState } from 'react';
import {
    DatePicker,
    Descriptions,
    Form,
    Input,
    InputNumber,
    Modal,
    Select,
    Table,
    Tooltip,
} from 'antd';
import {
    DownloadOutlined,
    KeyOutlined,
    PlusOutlined,
    ReloadOutlined,
    StopOutlined,
    WarningOutlined,
} from '@ant-design/icons';
import dayjs from 'dayjs';
import api from '../utils/api';
import useIsMobile from '../hooks/useIsMobile';
import { message } from '../utils/feedback';

const { Option } = Select;

/**
 * 数量 + 单位的一体化输入框。
 *
 * 不用 antd 的 addonAfter：它在紧凑组里会给输入框和 addon 各画一份圆角，
 * 两个圆角贴在一起就会在接缝处露出底色，看着像断开的两块。
 * 这里外壳只画一个圆角，输入框退成无边框，单位做成同一块里的标签。
 */
function UnitField({ unit, ...props }) {
    return (
        <div className="unit-field">
            <InputNumber {...props} variant="borderless" />
            <span className="unit-field__unit">{unit}</span>
        </div>
    );
}

const BATCH_STATUS = {
    active: { label: '生效中', tone: 'ok' },
    voided: { label: '已作废', tone: 'neutral' },
};

const CODE_STATUS = {
    unused: { label: '未使用', tone: 'ok' },
    // 免登录站点按次扣卡后出现的状态：扣过一部分，但还有剩余次数
    partially_used: { label: '部分使用', tone: 'info' },
    used: { label: '已用完', tone: 'info' },
    void: { label: '已作废', tone: 'neutral' },
    expired: { label: '已过期', tone: 'warn' },
};

const DEFAULT_VALID_DAYS = 180;

const formatTime = (ms) => {
    if (!ms) return '—';
    const date = new Date(Number(ms));
    if (Number.isNaN(date.getTime())) return '—';
    const pad = (n) => String(n).padStart(2, '0');
    return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`;
};

const toneTag = (meta, fallback) => (
    <span className={`tag tone-${(meta || fallback).tone}`}>{(meta || fallback).label}</span>
);

/** 导出接口失败时响应体是 Blob，需要先转文本再解析，否则只能提示「操作异常」。 */
const readBlobError = async (error) => {
    const data = error?.response?.data;
    if (data instanceof Blob) {
        try {
            const parsed = JSON.parse(await data.text());
            return parsed.message || parsed.error || '';
        } catch {
            return '';
        }
    }
    return error?.response?.data?.message || '';
};

const saveBlob = (blob, filename) => {
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = filename;
    document.body.appendChild(link);
    link.click();
    link.remove();
    // 立即 revoke 在部分浏览器会让下载变空文件，交回事件循环更稳。
    setTimeout(() => URL.revokeObjectURL(url), 1000);
};

const copyText = async (text) => {
    try {
        await navigator.clipboard.writeText(text);
        return true;
    } catch {
        // 非 HTTPS 或权限被拒时降级到 execCommand，内网部署很常见。
        try {
            const area = document.createElement('textarea');
            area.value = text;
            area.style.position = 'fixed';
            area.style.opacity = '0';
            document.body.appendChild(area);
            area.select();
            const ok = document.execCommand('copy');
            area.remove();
            return ok;
        } catch {
            return false;
        }
    }
};

const CardSecrets = () => {
    const isMobile = useIsMobile();

    const [batches, setBatches] = useState([]);
    const [loading, setLoading] = useState(false);
    const [total, setTotal] = useState(0);
    const [query, setQuery] = useState({ page: 1, limit: 15, status: '' });
    const [categories, setCategories] = useState([]);

    // 新建批次
    const [createOpen, setCreateOpen] = useState(false);
    const [createLoading, setCreateLoading] = useState(false);
    const [form] = Form.useForm();

    // 生成结果（明文只在这里出现一次）
    const [result, setResult] = useState(null);

    // 批次详情
    const [detailBatchId, setDetailBatchId] = useState('');
    const [detail, setDetail] = useState(null);
    const [detailLoading, setDetailLoading] = useState(false);
    const [codes, setCodes] = useState([]);
    const [codesTotal, setCodesTotal] = useState(0);
    const [codesLoading, setCodesLoading] = useState(false);
    const [codeQuery, setCodeQuery] = useState({ page: 1, limit: 10, status: '', suffix: '' });
    // 单卡作废后要同时刷新详情统计和列表，用计数器比重复 setState 更直白。
    const [refreshKey, setRefreshKey] = useState(0);

    // 导出 / 作废确认
    const [exportTarget, setExportTarget] = useState(null);
    const [exportLoading, setExportLoading] = useState(false);
    const [voidTarget, setVoidTarget] = useState(null);
    const [voidLoading, setVoidLoading] = useState(false);

    const fetchBatches = useCallback(async () => {
        setLoading(true);
        try {
            const res = await api.get('/v1/card-secrets/batches', { params: query });
            if (res.data.ok || res.data.code === 200) {
                setBatches(res.data.data?.list || []);
                setTotal(res.data.data?.total || 0);
            }
        } catch (error) {
            message.error(error?.response?.data?.message || '卡密批次加载失败');
        } finally {
            setLoading(false);
        }
    }, [query]);

    useEffect(() => {
        let cancelled = false;
        Promise.resolve().then(() => {
            if (!cancelled) void fetchBatches();
        });
        return () => { cancelled = true; };
    }, [fetchBatches]);

    const fetchCategories = useCallback(async () => {
        try {
            const res = await api.get('/course-category/admin/list', { params: { limit: 100 } });
            if (res.data.code === 200) setCategories(res.data.data?.list || []);
        } catch {
            // 分类拉不到不阻塞列表，弹窗里会提示「暂无可用分类」
        }
    }, []);

    useEffect(() => {
        let cancelled = false;
        Promise.resolve().then(() => {
            if (!cancelled) void fetchCategories();
        });
        return () => { cancelled = true; };
    }, [fetchCategories]);

    // ===== 详情：批次信息 + 卡密分页 =====
    useEffect(() => {
        if (!detailBatchId) return undefined;
        let cancelled = false;
        Promise.resolve().then(() => {
            if (cancelled) return;
            setDetailLoading(true);
            api.get(`/v1/card-secrets/batches/${detailBatchId}`)
                .then((res) => {
                    if (!cancelled && (res.data.ok || res.data.code === 200)) {
                        setDetail(res.data.data || null);
                    }
                })
                .catch((error) => {
                    if (!cancelled) message.error(error?.response?.data?.message || '批次详情加载失败');
                })
                .finally(() => {
                    if (!cancelled) setDetailLoading(false);
                });
        });
        return () => { cancelled = true; };
    }, [detailBatchId, refreshKey]);

    useEffect(() => {
        if (!detailBatchId) return undefined;
        let cancelled = false;
        Promise.resolve().then(() => {
            if (cancelled) return;
            setCodesLoading(true);
            api.get('/v1/card-secrets', { params: { ...codeQuery, batchId: detailBatchId } })
                .then((res) => {
                    if (!cancelled && (res.data.ok || res.data.code === 200)) {
                        setCodes(res.data.data?.list || []);
                        setCodesTotal(res.data.data?.total || 0);
                    }
                })
                .catch((error) => {
                    if (!cancelled) message.error(error?.response?.data?.message || '卡密列表加载失败');
                })
                .finally(() => {
                    if (!cancelled) setCodesLoading(false);
                });
        });
        return () => { cancelled = true; };
    }, [detailBatchId, codeQuery, refreshKey]);

    const openCreate = () => {
        fetchCategories();
        // 先清空：上一次取消时填的批次名和次数不能带进这一批
        form.resetFields();
        form.setFieldsValue({
            count: 50,
            totalTimes: 1,
            expiresAt: dayjs().add(DEFAULT_VALID_DAYS, 'day').endOf('day'),
            name: '',
            categoryId: undefined,
            amountYuan: null,
            remark: '',
        });
        setCreateOpen(true);
    };

    const handleCreate = async () => {
        let values;
        try {
            values = await form.validateFields();
        } catch {
            return;
        }

        setCreateLoading(true);
        try {
            const res = await api.post('/v1/card-secrets/batches', {
                name: values.name,
                categoryId: values.categoryId,
                count: values.count,
                totalTimes: values.totalTimes,
                amountCents: values.amountYuan ? Math.round(Number(values.amountYuan) * 100) : 0,
                expiresAt: values.expiresAt ? values.expiresAt.toDate().toISOString() : null,
                remark: values.remark || '',
            });
            if (res.data.ok || res.data.code === 200 || res.data.code === 201) {
                const data = res.data.data || {};
                setCreateOpen(false);
                setResult({
                    batchId: data.batchId,
                    count: data.count,
                    totalTimes: data.totalTimes,
                    codes: data.codes || [],
                    batchName: values.name,
                    categoryName: categories.find((item) => item._id === values.categoryId)?.name || '',
                });
                setQuery((prev) => ({ ...prev, page: 1 }));
                message.success(`已生成 ${data.count} 张卡密`);
            } else {
                message.error(res.data.message || '生成失败');
            }
        } catch (error) {
            message.error(error?.response?.data?.message || '生成失败');
        } finally {
            setCreateLoading(false);
        }
    };

    const handleExport = async () => {
        if (!exportTarget) return;
        setExportLoading(true);
        try {
            const res = await api.get(`/v1/card-secrets/batches/${exportTarget.batchId}/export`, {
                params: { confirm: true },
                responseType: 'blob',
                timeout: 60000,
            });
            saveBlob(new Blob([res.data], { type: 'text/csv;charset=utf-8' }), `卡密-${exportTarget.name || exportTarget.batchId}.csv`);
            setExportTarget(null);
            message.success('已开始下载');
        } catch (error) {
            message.error((await readBlobError(error)) || '导出失败');
        } finally {
            setExportLoading(false);
        }
    };

    const handleVoid = async () => {
        if (!voidTarget) return;
        setVoidLoading(true);
        try {
            const url = voidTarget.type === 'batch'
                ? `/v1/card-secrets/batches/${voidTarget.batchId}/void`
                : `/v1/card-secrets/${voidTarget.codeId}/void`;
            const res = await api.post(url);
            if (res.data.ok || res.data.code === 200) {
                message.success(res.data.message || '已作废');
                setVoidTarget(null);
                fetchBatches();
                setRefreshKey((key) => key + 1);
                if (voidTarget.type === 'batch' && detailBatchId === voidTarget.batchId) {
                    closeDetail();
                }
            } else {
                message.error(res.data.message || '作废失败');
            }
        } catch (error) {
            message.error(error?.response?.data?.message || '作废失败');
        } finally {
            setVoidLoading(false);
        }
    };

    const openDetail = (record) => {
        // 先清掉上一个批次，否则打开新批次时会闪一帧旧数据
        setDetail(null);
        setCodes([]);
        setCodesTotal(0);
        setCodeQuery({ page: 1, limit: 10, status: '', suffix: '' });
        setDetailBatchId(record.batchId);
    };

    const closeDetail = () => {
        setDetailBatchId('');
        setDetail(null);
        setCodes([]);
        setCodesTotal(0);
    };

    const downloadCreatedCsv = () => {
        if (!result) return;
        const header = 'code,batchName,categoryName,totalTimes\n';
        const categoryName = result.categoryName || '';
        const lines = result.codes.map((code) => (
            [code, result.batchName, categoryName, result.totalTimes]
                .map((cell) => {
                    const text = String(cell ?? '');
                    return /[",\n]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text;
                })
                .join(',')
        ));
        saveBlob(
            new Blob([`\uFEFF${header}${lines.join('\r\n')}`], { type: 'text/csv;charset=utf-8' }),
            `卡密-${result.batchId}.csv`
        );
    };

    const columns = [
        {
            title: '批次',
            dataIndex: 'name',
            width: 240,
            render: (text, record) => (
                <div className="cell-stack">
                    <strong className="cell-strong">{text}</strong>
                    <span className="cell-sub cell-mono">{record.batchId}</span>
                </div>
            ),
        },
        {
            title: '网课平台',
            dataIndex: 'categoryName',
            width: 160,
            render: (text) => <span className="tag tone-violet">{text || '未知分类'}</span>,
        },
        {
            title: '单卡次数',
            dataIndex: 'totalTimes',
            width: 100,
            render: (value) => <strong className="cell-progress">{value} 次</strong>,
        },
        {
            title: '数量',
            dataIndex: 'count',
            width: 84,
            render: (value) => <span className="muted">{value} 张</span>,
        },
        {
            title: '使用情况',
            key: 'usage',
            width: 176,
            render: (_, record) => {
                const stats = record.stats || {};
                const used = (stats.used || 0) + (stats.partially_used || 0) + (stats.void || 0) + (stats.expired || 0);
                const percent = record.count ? Math.round((used / record.count) * 100) : 0;
                return (
                    <div className="cell-stack">
                        <span className="cell-sub">
                            已用 {(stats.used || 0) + (stats.partially_used || 0)} / 未用 {stats.unused || 0}
                            {stats.void ? ` / 作废 ${stats.void}` : ''}
                        </span>
                        <span className="usage-bar" aria-hidden="true">
                            <span className="usage-bar-fill" style={{ width: `${percent}%` }} />
                        </span>
                    </div>
                );
            },
        },
        {
            title: '状态',
            dataIndex: 'status',
            width: 96,
            render: (value) => toneTag(BATCH_STATUS[value], { label: '未知', tone: 'neutral' }),
        },
        {
            title: '有效期至',
            dataIndex: 'expiresAt',
            width: 150,
            render: (value) => <span className="cell-sub">{value ? formatTime(value) : '长期有效'}</span>,
        },
        {
            title: '操作',
            key: 'action',
            width: 168,
            align: 'right',
            render: (_, record) => (
                <span className="row-actions">
                    <Tooltip title="查看批次内每张卡的状态">
                        <button type="button" className="icon-action" onClick={() => openDetail(record)} aria-label="查看批次详情">
                            <KeyOutlined />
                        </button>
                    </Tooltip>
                    <Tooltip title="导出明文 CSV（会记审计）">
                        <button
                            type="button"
                            className="icon-action"
                            onClick={() => setExportTarget(record)}
                            aria-label="导出卡密"
                        >
                            <DownloadOutlined />
                        </button>
                    </Tooltip>
                    <Tooltip title={record.status === 'voided' ? '批次已作废' : '只作废未使用的卡'}>
                        <button
                            type="button"
                            className="icon-action danger"
                            disabled={record.status === 'voided'}
                            onClick={() => setVoidTarget({ type: 'batch', batchId: record.batchId, name: record.name })}
                            aria-label="作废批次"
                        >
                            <StopOutlined />
                        </button>
                    </Tooltip>
                </span>
            ),
        },
    ];

    const codeColumns = [
        {
            title: '卡号末位',
            dataIndex: 'codeSuffix',
            width: 120,
            render: (value) => <span className="cell-mono">{value ? `••••-${value}` : '—'}</span>,
        },
        {
            title: '状态',
            dataIndex: 'status',
            width: 100,
            render: (value) => toneTag(CODE_STATUS[value], { label: '未知', tone: 'neutral' }),
        },
        {
            title: '次数',
            dataIndex: 'totalTimes',
            width: 72,
            render: (value) => `${value} 次`,
        },
        {
            title: '使用 / 作废时间',
            key: 'time',
            render: (_, record) => (
                <span className="cell-sub">
                    {record.firstUsedAt ? `使用 ${formatTime(record.firstUsedAt)}` : ''}
                    {record.voidedAt ? `作废 ${formatTime(record.voidedAt)}` : ''}
                    {!record.firstUsedAt && !record.voidedAt ? '—' : ''}
                </span>
            ),
        },
        {
            title: '操作',
            key: 'action',
            width: 72,
            align: 'right',
            render: (_, record) => (
                (record.status === 'unused' || record.status === 'partially_used') ? (
                    <Tooltip title="作废这张卡">
                        <button
                            type="button"
                            className="icon-action danger"
                            onClick={() => setVoidTarget({ type: 'code', codeId: record._id, suffix: record.codeSuffix })}
                            aria-label="作废卡密"
                        >
                            <StopOutlined />
                        </button>
                    </Tooltip>
                ) : <span className="muted">—</span>
            ),
        },
    ];

    return (
        <div className="page-view fade-in">
            <div className="page-head">
                <div>
                    <h1>卡密</h1>
                    <p>一张卡对应若干次下单额度，用户核销后自动入账。明文只在生成和导出时出现。</p>
                </div>
            </div>

            <section className="panel">
                <div className="toolbar-row">
                    <Select
                        placeholder="全部状态"
                        style={{ minWidth: 132 }}
                        allowClear
                        value={query.status || undefined}
                        onChange={(value) => setQuery((prev) => ({ ...prev, status: value || '', page: 1 }))}
                    >
                        <Option value="active">生效中</Option>
                        <Option value="voided">已作废</Option>
                    </Select>
                    <span className="toolbar-spacer" />
                    <span className="toolbar-count">共 {total} 批</span>
                    <button
                        type="button"
                        className="btn btn-sm"
                        onClick={fetchBatches}
                        disabled={loading}
                    >
                        <ReloadOutlined spin={loading} />
                        刷新
                    </button>
                    <button type="button" className="btn btn-sm btn-primary" onClick={openCreate}>
                        <PlusOutlined />
                        生成卡密
                    </button>
                </div>

                {!isMobile ? (
                    <Table
                        columns={columns}
                        dataSource={batches}
                        rowKey="batchId"
                        loading={loading}
                        scroll={{ x: 'max-content' }}
                        pagination={{
                            current: query.page,
                            pageSize: query.limit,
                            total,
                            showSizeChanger: true,
                            showTotal: (count) => `共 ${count} 批`,
                            style: { padding: '12px 16px' },
                        }}
                        onChange={(pagination) => setQuery((prev) => ({
                            ...prev,
                            page: pagination.current,
                            limit: pagination.pageSize,
                        }))}
                    />
                ) : (
                    <div className="panel-body">
                        {loading ? (
                            <div className="ops-loading">正在加载卡密…</div>
                        ) : batches.length === 0 ? (
                            <div className="ops-empty">还没有生成过卡密</div>
                        ) : (
                            <div className="view-stack">
                                {batches.map((record) => (
                                    <article key={record.batchId} className="list-card">
                                        <div className="list-card-head">
                                            <span className="list-card-title">{record.name}</span>
                                            {toneTag(BATCH_STATUS[record.status], { label: '未知', tone: 'neutral' })}
                                        </div>
                                        <div className="cell-tags">
                                            <span className="tag tone-violet">{record.categoryName || '未知分类'}</span>
                                            <span className="tag tone-neutral">{record.totalTimes} 次 / 张</span>
                                            <span className="tag tone-neutral">{record.count} 张</span>
                                        </div>
                                        <dl className="list-meta">
                                            <div>
                                                <dt>已用 / 未用</dt>
                                                <dd>{record.stats?.used || 0} / {record.stats?.unused || 0}</dd>
                                            </div>
                                            <div>
                                                <dt>有效期至</dt>
                                                <dd>{record.expiresAt ? formatTime(record.expiresAt) : '长期有效'}</dd>
                                            </div>
                                        </dl>
                                        <div className="list-card-foot">
                                            <span className="cell-sub">{formatTime(record.createdAt)} 生成</span>
                                            <span className="row-actions">
                                                <button type="button" className="btn btn-sm" onClick={() => openDetail(record)}>
                                                    详情
                                                </button>
                                                <button type="button" className="btn btn-sm" onClick={() => setExportTarget(record)}>
                                                    导出
                                                </button>
                                                {record.status !== 'voided' && (
                                                    <button
                                                        type="button"
                                                        className="btn btn-sm btn-danger"
                                                        onClick={() => setVoidTarget({ type: 'batch', batchId: record.batchId, name: record.name })}
                                                    >
                                                        作废
                                                    </button>
                                                )}
                                            </span>
                                        </div>
                                    </article>
                                ))}
                            </div>
                        )}
                    </div>
                )}
            </section>

            {/* ===== 生成卡密 ===== */}
            <Modal
                title={<span className="panel-title"><PlusOutlined /><span>生成卡密</span></span>}
                open={createOpen}
                onCancel={() => setCreateOpen(false)}
                onOk={handleCreate}
                confirmLoading={createLoading}
                okText="生成"
                cancelText="取消"
                width={isMobile ? '94%' : 620}
                style={{ top: isMobile ? 12 : 48 }}
                styles={{ body: { maxHeight: '70vh', overflowY: 'auto', paddingTop: 4 } }}
                destroyOnHidden
            >
                <div className="hint is-warn" style={{ marginBottom: 16 }}>
                    <strong>明文只显示一次</strong>
                    <span>生成后请立即复制或下载；之后要再拿明文只能走「导出」，会记录审计。</span>
                </div>

                <Form form={form} layout="vertical" requiredMark="optional">
                    <Form.Item
                        name="name"
                        label="批次名称"
                        rules={[{ required: true, message: '请输入批次名称' }]}
                    >
                        <Input placeholder="例：12 月学习通全包 1 次卡" maxLength={80} />
                    </Form.Item>

                    <Form.Item
                        name="categoryId"
                        label="绑定网课平台"
                        rules={[{ required: true, message: '请选择平台分类' }]}
                    >
                        <Select
                            placeholder={categories.length ? '选择这批卡可下单的平台' : '暂无可用分类'}
                            showSearch
                            optionFilterProp="label"
                            options={categories.map((item) => ({
                                value: item._id,
                                label: `${item.name}${item.status === 1 ? '' : '（已下架）'}`,
                            }))}
                        />
                    </Form.Item>

                    <div style={{ display: 'flex', gap: 12 }}>
                        <Form.Item
                            name="count"
                            label="生成数量"
                            style={{ flex: 1 }}
                            rules={[{ required: true, message: '请输入数量' }]}
                        >
                            <UnitField unit="张" min={1} max={500} precision={0} />
                        </Form.Item>
                        <Form.Item
                            name="totalTimes"
                            label="单卡次数"
                            style={{ flex: 1 }}
                            rules={[{ required: true, message: '请输入次数' }]}
                        >
                            <UnitField unit="次" min={1} max={999} precision={0} />
                        </Form.Item>
                    </div>

                    <div style={{ display: 'flex', gap: 12 }}>
                        <Form.Item name="amountYuan" label="参考面值（元）" style={{ flex: 1 }}>
                            <InputNumber min={0} precision={2} style={{ width: '100%' }} placeholder="仅记录，不参与扣费" />
                        </Form.Item>
                        <Form.Item name="expiresAt" label="有效期至" style={{ flex: 1 }}>
                            <DatePicker
                                showTime={{ format: 'HH:mm' }}
                                format="YYYY-MM-DD HH:mm"
                                style={{ width: '100%' }}
                                placeholder="留空为长期有效"
                            />
                        </Form.Item>
                    </div>

                    <Form.Item name="remark" label="备注">
                        <Input placeholder="渠道、代理或用途，便于日后对账" maxLength={200} />
                    </Form.Item>
                </Form>
            </Modal>

            {/* ===== 生成结果：明文只出现这一次 ===== */}
            <Modal
                title={<span className="panel-title"><KeyOutlined /><span>卡密已生成</span></span>}
                open={Boolean(result)}
                onCancel={() => setResult(null)}
                footer={[
                    <button
                        key="copy"
                        type="button"
                        className="btn btn-sm"
                        onClick={async () => {
                            const ok = await copyText((result?.codes || []).join('\n'));
                            if (ok) message.success('已复制全部卡密');
                            else message.error('复制失败，请手动全选复制');
                        }}
                    >
                        复制全部
                    </button>,
                    <button key="csv" type="button" className="btn btn-sm" onClick={downloadCreatedCsv}>
                        下载 CSV
                    </button>,
                    <button key="done" type="button" className="btn btn-sm btn-primary" onClick={() => setResult(null)}>
                        我已保存
                    </button>,
                ]}
                width={isMobile ? '94%' : 620}
                style={{ top: isMobile ? 12 : 48 }}
                styles={{ body: { paddingTop: 4 } }}
                destroyOnHidden
            >
                <div className="hint is-warn" style={{ marginBottom: 14 }}>
                    <strong>关闭后不再显示明文</strong>
                    <span>共 {result?.count} 张，每张 {result?.totalTimes} 次。请现在复制或下载保存。</span>
                </div>
                <Input.TextArea
                    value={(result?.codes || []).join('\n')}
                    readOnly
                    autoSize={{ minRows: 8, maxRows: 16 }}
                    className="cell-mono"
                />
            </Modal>

            {/* ===== 批次详情 ===== */}
            <Modal
                title={<span className="panel-title"><KeyOutlined /><span>{detail?.batch?.name || '批次详情'}</span></span>}
                open={Boolean(detailBatchId)}
                onCancel={closeDetail}
                footer={null}
                width={isMobile ? '94%' : 900}
                style={{ top: isMobile ? 12 : 40 }}
                styles={{ body: { maxHeight: '72vh', overflowY: 'auto', paddingTop: 4 } }}
                destroyOnHidden
            >
                <Descriptions
                    size="small"
                    column={isMobile ? 1 : 2}
                    items={[
                        { key: 'batchId', label: '批次 ID', children: <span className="cell-mono">{detail?.batch?.batchId}</span> },
                        { key: 'category', label: '网课平台', children: detail?.batch?.categoryName || '—' },
                        { key: 'times', label: '单卡次数', children: `${detail?.batch?.totalTimes || 0} 次` },
                        { key: 'count', label: '生成数量', children: `${detail?.batch?.count || 0} 张` },
                        { key: 'unused', label: '未使用', children: detail?.stats?.unused ?? 0 },
                        { key: 'partially_used', label: '部分使用', children: detail?.stats?.partially_used ?? 0 },
                        { key: 'used', label: '已用完', children: detail?.stats?.used ?? 0 },
                        { key: 'void', label: '已作废', children: detail?.stats?.void ?? 0 },
                        { key: 'expires', label: '有效期至', children: detail?.batch?.expiresAt ? formatTime(detail.batch.expiresAt) : '长期有效' },
                        { key: 'created', label: '生成时间', children: formatTime(detail?.batch?.createdAt) },
                        { key: 'amount', label: '参考面值', children: detail?.batch?.amountCents ? `¥${(detail.batch.amountCents / 100).toFixed(2)}` : '—' },
                        { key: 'remark', label: '备注', children: detail?.batch?.remark || '—', span: 2 },
                    ]}
                />

                <div className="toolbar-row" style={{ marginTop: 8 }}>
                    <Input
                        placeholder="按卡号末 4 位搜索"
                        allowClear
                        style={{ maxWidth: 180 }}
                        onChange={(event) => setCodeQuery((prev) => ({
                            ...prev,
                            suffix: event.target.value.trim().toUpperCase(),
                            page: 1,
                        }))}
                    />
                    <Select
                        placeholder="全部状态"
                        style={{ minWidth: 120 }}
                        allowClear
                        onChange={(value) => setCodeQuery((prev) => ({ ...prev, status: value || '', page: 1 }))}
                    >
                        <Option value="unused">未使用</Option>
                        <Option value="partially_used">部分使用</Option>
                        <Option value="used">已用完</Option>
                        <Option value="void">已作废</Option>
                        <Option value="expired">已过期</Option>
                    </Select>
                    <span className="toolbar-spacer" />
                    <button
                        type="button"
                        className="btn btn-sm"
                        onClick={() => setExportTarget({ batchId: detailBatchId, name: detail?.batch?.name })}
                    >
                        <DownloadOutlined />
                        导出明文
                    </button>
                </div>

                <Table
                    columns={codeColumns}
                    dataSource={codes}
                    rowKey="_id"
                    loading={codesLoading || detailLoading}
                    size="small"
                    scroll={{ x: 'max-content' }}
                    pagination={{
                        current: codeQuery.page,
                        pageSize: codeQuery.limit,
                        total: codesTotal,
                        showSizeChanger: false,
                        showTotal: (count) => `共 ${count} 张`,
                        style: { padding: '8px 4px' },
                    }}
                    onChange={(pagination) => setCodeQuery((prev) => ({ ...prev, page: pagination.current }))}
                />
            </Modal>

            {/* ===== 导出确认 ===== */}
            <Modal
                open={Boolean(exportTarget)}
                onCancel={() => setExportTarget(null)}
                footer={null}
                width={isMobile ? '90%' : 420}
                centered
                destroyOnHidden
            >
                <div style={{ textAlign: 'center' }}>
                    <span className="danger-glyph"><DownloadOutlined /></span>
                    <h3 style={{ margin: '0 0 12px', fontSize: 15, fontWeight: 680 }}>导出明文卡密？</h3>
                    <div className="hint is-danger" style={{ marginBottom: 12, textAlign: 'left' }}>
                        <strong>导出即等于现金</strong>
                        <span>文件包含可直接使用的卡号，请只在可信设备上打开，用完及时删除。本次操作会记入审计。</span>
                    </div>
                    <p className="settings-note" style={{ marginBottom: 20 }}>
                        批次：{exportTarget?.name}。每小时最多导出 5 次。
                    </p>
                    <div style={{ display: 'flex', gap: 10 }}>
                        <button type="button" className="btn btn-secondary" style={{ flex: 1 }} onClick={() => setExportTarget(null)}>
                            取消
                        </button>
                        <button
                            type="button"
                            className="btn btn-primary"
                            style={{ flex: 1 }}
                            disabled={exportLoading}
                            onClick={handleExport}
                        >
                            {exportLoading ? '导出中…' : '确认导出'}
                        </button>
                    </div>
                </div>
            </Modal>

            {/* ===== 作废确认 ===== */}
            <Modal
                open={Boolean(voidTarget)}
                onCancel={() => setVoidTarget(null)}
                footer={null}
                width={isMobile ? '90%' : 420}
                centered
                destroyOnHidden
            >
                <div style={{ textAlign: 'center' }}>
                    <span className="danger-glyph"><WarningOutlined /></span>
                    <h3 style={{ margin: '0 0 12px', fontSize: 15, fontWeight: 680 }}>
                        {voidTarget?.type === 'batch' ? '作废整批未使用的卡密？' : '作废这张卡密？'}
                    </h3>
                    <div className="hint is-danger" style={{ marginBottom: 12, textAlign: 'left' }}>
                        <strong>作废后不能恢复</strong>
                        <span>
                            {voidTarget?.type === 'batch'
                                ? '该批次中尚未使用的卡会立即失效，已使用的卡不受影响。'
                                : `卡号末位 ••••-${voidTarget?.suffix || ''} 会立即失效。`}
                        </span>
                    </div>
                    <div style={{ display: 'flex', gap: 10 }}>
                        <button type="button" className="btn btn-secondary" style={{ flex: 1 }} onClick={() => setVoidTarget(null)}>
                            取消
                        </button>
                        <button
                            type="button"
                            className="btn btn-danger"
                            style={{ flex: 1 }}
                            disabled={voidLoading}
                            onClick={handleVoid}
                        >
                            {voidLoading ? '处理中…' : '确认作废'}
                        </button>
                    </div>
                </div>
            </Modal>
        </div>
    );
};

export default CardSecrets;
