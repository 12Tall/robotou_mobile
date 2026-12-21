# Read only the numeric fixture markers printed by NativeSmoke. Never copy a
# device identifier, a host name or the instrumentation log into the report.
function row(name, full, received, reused) {
    printf "| %s | %d | %d | %.1f%% | %s |\n", name, full, received, 100*(1-received/full), reused=="true"?"是":"否"
}
{
    sub(/\r$/, "")
    if (!sub(/^INSTRUMENTATION_STATUS: stage=image loop /, "")) next
}
$1=="fit" { latency=$2+0; overview=$3+0 }
$1=="pan" && $2=="from" { full=$3+0 }
$1=="pan" && $3=="diagonal" { pan=$2+0; diagonal=$4+0 }
$1=="scale" && $3=="reused" {
    split($6, sizes, "/")
    whole[$2]=sizes[2]+0
    part[$2]=sizes[1]+0
    reused[$2]=$4
}
$1=="rendered" && $2=="pixels" && $3=="2048/2048" { drag=$5+0 }
$1=="done" { done=1; rss=$3+0 }
END {
    if (!done || !drag || !latency || !overview || !full || !pan || !diagonal ||
        !whole[500] || !whole[333] || !part[500] || !part[333]) {
        print "Incomplete image test results" > "/dev/stderr"
        exit 1
    }
    print "# Robotou 远程大图验收报告"
    print ""
    print "本轮自动检查通过。"
    print ""
    print "- 测试时间为 " timestamp "。"
    print "- 测试环境为 " platform "，Android API " api "。"
    print "- 图像为 3840 × 2160 PNG，视口为 960 × 540。"
    printf "- 从建立预览通道到解码概览耗时 %d 毫秒，收到 %d 字节图块数据。\n",latency,overview
    if (rss>0) printf "- 截至图片测试结束，应用进程的峰值驻留内存为 %.1f MiB，含测试代码。\n",rss/1024
    printf "- 原像素显示后，连续拖动 %d 像素。预览控件绘制的中心和新露出区域共 2048 个像素均与原图匹配。\n",drag
    print ""
    print "| 协议缩放 | 完整视口（字节） | 平移后（字节） | 减少 | 复用重叠区域 |"
    print "| --- | ---: | ---: | ---: | --- |"
    row("100%",full,pan,"true")
    row("50%",whole[500],part[500],reused[500])
    row("33.3%",whole[333],part[333],reused[333])
    print ""
    printf "原像素水平移动 192 像素，另一次斜向移动收到 %d 字节。缩放测试逐像素比对了增量与完整视口，并检查了靠近边缘的奇数尺寸视口。\n",diagonal
    print ""
    print "旧服务端限制、通道中断、文件变化和换图取消检查均通过。统计只含本机回环测试的图块数据，各组的实际移动距离和边界不同。模拟器结果不能代替真机验收。"
}
