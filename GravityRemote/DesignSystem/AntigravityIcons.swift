import SwiftUI
import UIKit

/// Antigravity 专属精密几何矢量图标体系（Google Material 几何秩序 × Codex/Linear 精密线性语言）
/// - 统一 24×24 归一化坐标系与圆角描边规范，彻底告别千篇一律的系统标准图标
/// - 同一套矢量绘制逻辑同时支持 SwiftUI 任意尺寸无锯齿渲染与 iOS TabBar 原生 Template UIImage 渲染
enum AgyIconKind: String, Hashable, Sendable {
    // 底部主导航 3 Tab
    case workspaceTab
    case threadsTab
    case settingsTab

    // 顶栏与常用交互
    case search
    case compose
    case refreshOrbit
    case viewTree
    case viewTimeline
    case moreDots
    case close

    // 工作区、项目与代码语义
    case workspaceFolder
    case workspaceFolderOpen
    case newProject
    case globalOrbit
    case gitBranch
    case hostTerminal
    case codeFiles
    case diffReview
    case terminalCommand

    // 对话、思考、计划与审批
    case planChecklist
    case shieldApproval
    case sparkleTrace
    case contextGauge
    case sendArrow
    case stopSquare
    case slashCommand
    case watchSync
    case pin
    case star
    case copy
    case share
    case plus
    case activityPulse
}

struct AgyIcon: View {
    let kind: AgyIconKind
    var size: CGFloat = 18
    var weight: CGFloat = 1.65
    var filled: Bool = false

    var body: some View {
        Canvas { context, canvasSize in
            let rect = CGRect(origin: .zero, size: canvasSize)
            let side = min(rect.width, rect.height)
            let scale = side / 24.0
            let ox = (rect.width - side) * 0.5
            let oy = (rect.height - side) * 0.5
            let strokeWidth = max(1.15, weight * (side / 20.0))

            context.withCGContext { cg in
                cg.saveGState()
                cg.translateBy(x: ox, y: oy)
                cg.scaleBy(x: scale, y: scale)
                cg.setLineCap(.round)
                cg.setLineJoin(.round)
                Self.draw(kind: kind, in: cg, lineWidth: strokeWidth / scale, filled: filled)
                cg.restoreGState()
            }
        }
        .foregroundStyle(.primary)
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }

    /// 供需要 tint / foregroundStyle 继承的场景直接渲染为模板 Image（完美适配 Button、Label、TabView、Liquid Glass）
    @MainActor
    static func templateImage(
        _ kind: AgyIconKind,
        size: CGFloat = 22,
        weight: CGFloat = 1.75,
        filled: Bool = false
    ) -> UIImage {
        let key = "\(kind.rawValue)-\(Int((size * 10).rounded()))-\(Int((weight * 100).rounded()))-\(filled ? 1 : 0)"
        if let cached = templateCache[key] {
            return cached
        }
        let format = UIGraphicsImageRendererFormat()
        format.scale = 3.0
        format.opaque = false
        let renderer = UIGraphicsImageRenderer(size: CGSize(width: size, height: size), format: format)
        let img = renderer.image { ctx in
            let cg = ctx.cgContext
            let scale = size / 24.0
            cg.saveGState()
            cg.scaleBy(x: scale, y: scale)
            cg.setStrokeColor(UIColor.black.cgColor)
            cg.setFillColor(UIColor.black.cgColor)
            cg.setLineCap(.round)
            cg.setLineJoin(.round)
            draw(kind: kind, in: cg, lineWidth: max(1.25, weight * (size / 20.0)) / scale, filled: filled)
            cg.restoreGState()
        }
        .withRenderingMode(.alwaysTemplate)
        templateCache[key] = img
        return img
    }

    @MainActor
    private static var templateCache: [String: UIImage] = [:]

    // MARK: - 24×24 精密几何矢量绘制

    private static func draw(kind: AgyIconKind, in cg: CGContext, lineWidth: CGFloat, filled: Bool) {
        cg.setLineWidth(lineWidth)

        func strokeRoundedRect(_ rect: CGRect, radius: CGFloat) {
            let p = UIBezierPath(roundedRect: rect, cornerRadius: radius)
            cg.addPath(p.cgPath)
            cg.strokePath()
        }

        func fillRoundedRect(_ rect: CGRect, radius: CGFloat) {
            let p = UIBezierPath(roundedRect: rect, cornerRadius: radius)
            cg.addPath(p.cgPath)
            cg.fillPath()
        }

        func strokeLine(_ x1: CGFloat, _ y1: CGFloat, _ x2: CGFloat, _ y2: CGFloat) {
            cg.move(to: CGPoint(x: x1, y: y1))
            cg.addLine(to: CGPoint(x: x2, y: y2))
            cg.strokePath()
        }

        func strokeCircle(cx: CGFloat, cy: CGFloat, r: CGFloat) {
            cg.addEllipse(in: CGRect(x: cx - r, y: cy - r, width: r * 2, height: r * 2))
            cg.strokePath()
        }

        func fillCircle(cx: CGFloat, cy: CGFloat, r: CGFloat) {
            cg.addEllipse(in: CGRect(x: cx - r, y: cy - r, width: r * 2, height: r * 2))
            cg.fillPath()
        }

        switch kind {
        // 1. 工作台 Tab：非对称 Bento 精密仪表盘（左竖长主模块 + 右上聚焦圆点卡 + 右下趋势格）
        case .workspaceTab:
            let left = CGRect(x: 3.0, y: 3.2, width: 7.8, height: 17.6)
            let topRight = CGRect(x: 13.2, y: 3.2, width: 7.8, height: 7.8)
            let bottomRight = CGRect(x: 13.2, y: 13.2, width: 7.8, height: 7.6)
            if filled {
                fillRoundedRect(left, radius: 2.5)
                fillRoundedRect(topRight, radius: 2.5)
                fillRoundedRect(bottomRight, radius: 2.5)
                cg.saveGState()
                cg.setBlendMode(.clear)
                strokeLine(5.4, 15.6, 8.4, 15.6)
                strokeLine(5.4, 12.6, 8.4, 12.6)
                fillCircle(cx: 17.1, cy: 7.1, r: 1.65)
                cg.restoreGState()
            } else {
                strokeRoundedRect(left, radius: 2.5)
                strokeRoundedRect(topRight, radius: 2.5)
                strokeRoundedRect(bottomRight, radius: 2.5)
                fillCircle(cx: 17.1, cy: 7.1, r: 1.35)
                strokeLine(5.5, 16.2, 8.3, 16.2)
            }

        // 2. 会话 / 工作区融合 Tab：Codex 风格侧栏工作区容器（左树节点 + 右线程对话线）
        case .threadsTab:
            let frame = CGRect(x: 2.8, y: 3.6, width: 18.4, height: 16.8)
            if filled {
                fillRoundedRect(frame, radius: 3.4)
                cg.saveGState()
                cg.setBlendMode(.clear)
                cg.setLineWidth(lineWidth * 0.92)
                strokeLine(8.8, 5.4, 8.8, 18.6)
                strokeLine(11.6, 9.2, 18.0, 9.2)
                strokeLine(11.6, 13.2, 16.4, 13.2)
                fillCircle(cx: 5.8, cy: 9.2, r: 1.2)
                fillCircle(cx: 5.8, cy: 13.4, r: 1.0)
                cg.restoreGState()
            } else {
                strokeRoundedRect(frame, radius: 3.4)
                strokeLine(8.8, 4.0, 8.8, 20.0)
                fillCircle(cx: 5.8, cy: 9.2, r: 1.15)
                fillCircle(cx: 5.8, cy: 13.8, r: 0.95)
                strokeLine(11.8, 9.2, 18.0, 9.2)
                strokeLine(11.8, 13.8, 16.2, 13.8)
            }

        // 3. 设置 Tab：精密工程滑杆三轨（取代呆板大齿轮）
        case .settingsTab:
            strokeLine(3.2, 6.4, 20.8, 6.4)
            strokeLine(3.2, 12.0, 20.8, 12.0)
            strokeLine(3.2, 17.6, 20.8, 17.6)
            if filled {
                fillCircle(cx: 8.6, cy: 6.4, r: 2.45)
                fillCircle(cx: 15.8, cy: 12.0, r: 2.45)
                fillCircle(cx: 10.2, cy: 17.6, r: 2.45)
            } else {
                cg.saveGState()
                cg.setBlendMode(.clear)
                fillCircle(cx: 8.6, cy: 6.4, r: 2.2)
                fillCircle(cx: 15.8, cy: 12.0, r: 2.2)
                fillCircle(cx: 10.2, cy: 17.6, r: 2.2)
                cg.restoreGState()
                strokeCircle(cx: 8.6, cy: 6.4, r: 2.15)
                strokeCircle(cx: 15.8, cy: 12.0, r: 2.15)
                strokeCircle(cx: 10.2, cy: 17.6, r: 2.15)
            }

        // 4. 精密几何放大镜（饱满光学占空比，适配液态玻璃胶囊）
        case .search:
            strokeCircle(cx: 10.2, cy: 10.2, r: 7.4)
            strokeLine(15.6, 15.6, 21.4, 21.4)

        // 5. 利落新建对话（大开口几何圆框 + 舒展斜笔）
        case .compose:
            let p = CGMutablePath()
            p.move(to: CGPoint(x: 13.0, y: 3.4))
            p.addLine(to: CGPoint(x: 5.8, y: 3.4))
            p.addArc(tangent1End: CGPoint(x: 2.6, y: 3.4), tangent2End: CGPoint(x: 2.6, y: 6.6), radius: 3.2)
            p.addLine(to: CGPoint(x: 2.6, y: 18.2))
            p.addArc(tangent1End: CGPoint(x: 2.6, y: 21.4), tangent2End: CGPoint(x: 5.8, y: 21.4), radius: 3.2)
            p.addLine(to: CGPoint(x: 17.4, y: 21.4))
            p.addArc(tangent1End: CGPoint(x: 20.6, y: 21.4), tangent2End: CGPoint(x: 20.6, y: 18.2), radius: 3.2)
            p.addLine(to: CGPoint(x: 20.6, y: 11.0))
            cg.addPath(p)
            cg.strokePath()

            // 精致斜笔主体
            let pen = CGMutablePath()
            pen.move(to: CGPoint(x: 9.6, y: 14.4))
            pen.addLine(to: CGPoint(x: 10.8, y: 10.4))
            pen.addLine(to: CGPoint(x: 18.4, y: 2.8))
            pen.addLine(to: CGPoint(x: 21.4, y: 5.8))
            pen.addLine(to: CGPoint(x: 13.8, y: 13.4))
            pen.closeSubpath()
            cg.addPath(pen)
            cg.strokePath()

        // 6. 双弧轨道刷新
        case .refreshOrbit:
            let a1 = CGMutablePath()
            a1.addArc(center: CGPoint(x: 12, y: 12), radius: 8.6, startAngle: -CGFloat.pi * 0.86, endAngle: -CGFloat.pi * 0.10, clockwise: false)
            cg.addPath(a1)
            cg.strokePath()
            strokeLine(20.1, 4.4, 20.4, 9.0)
            strokeLine(16.0, 8.6, 20.4, 9.0)

            let a2 = CGMutablePath()
            a2.addArc(center: CGPoint(x: 12, y: 12), radius: 8.6, startAngle: CGFloat.pi * 0.14, endAngle: CGFloat.pi * 0.90, clockwise: false)
            cg.addPath(a2)
            cg.strokePath()
            strokeLine(3.9, 19.6, 3.6, 15.0)
            strokeLine(8.0, 15.4, 3.6, 15.0)

        // 7. Codex 项目树视图（顶部迷你工作区文件夹 + 下方双支线程树干）
        case .viewTree:
            let f = CGMutablePath()
            f.move(to: CGPoint(x: 3.0, y: 8.8))
            f.addLine(to: CGPoint(x: 3.0, y: 4.8))
            f.addArc(tangent1End: CGPoint(x: 3.0, y: 2.8), tangent2End: CGPoint(x: 5.0, y: 2.8), radius: 2.0)
            f.addLine(to: CGPoint(x: 8.0, y: 2.8))
            f.addLine(to: CGPoint(x: 9.8, y: 4.6))
            f.addLine(to: CGPoint(x: 15.4, y: 4.6))
            f.addArc(tangent1End: CGPoint(x: 17.4, y: 4.6), tangent2End: CGPoint(x: 17.4, y: 6.6), radius: 2.0)
            f.addLine(to: CGPoint(x: 17.4, y: 8.8))
            f.addArc(tangent1End: CGPoint(x: 17.4, y: 10.8), tangent2End: CGPoint(x: 15.4, y: 10.8), radius: 2.0)
            f.addLine(to: CGPoint(x: 5.0, y: 10.8))
            f.addArc(tangent1End: CGPoint(x: 3.0, y: 10.8), tangent2End: CGPoint(x: 3.0, y: 8.8), radius: 2.0)
            f.closeSubpath()
            cg.addPath(f)
            cg.strokePath()

            strokeLine(6.6, 10.8, 6.6, 17.6)
            strokeLine(6.6, 15.0, 21.0, 15.0)

            let lowerBranch = CGMutablePath()
            lowerBranch.move(to: CGPoint(x: 6.6, y: 17.0))
            lowerBranch.addArc(tangent1End: CGPoint(x: 6.6, y: 20.2), tangent2End: CGPoint(x: 9.8, y: 20.2), radius: 2.6)
            lowerBranch.addLine(to: CGPoint(x: 18.6, y: 20.2))
            cg.addPath(lowerBranch)
            cg.strokePath()

        // 8. 时间流视图（清爽三圆点 + 错落时间线）
        case .viewTimeline:
            fillCircle(cx: 4.8, cy: 5.4, r: 1.85)
            fillCircle(cx: 4.8, cy: 12.0, r: 1.85)
            fillCircle(cx: 4.8, cy: 18.6, r: 1.85)
            strokeLine(9.8, 5.4, 21.2, 5.4)
            strokeLine(9.8, 12.0, 19.2, 12.0)
            strokeLine(9.8, 18.6, 16.4, 18.6)

        // 9. 三点菜单
        case .moreDots:
            fillCircle(cx: 4.6, cy: 12.0, r: 2.0)
            fillCircle(cx: 12.0, cy: 12.0, r: 2.0)
            fillCircle(cx: 19.4, cy: 12.0, r: 2.0)

        // 10. 关闭
        case .close:
            strokeLine(4.6, 4.6, 19.4, 19.4)
            strokeLine(19.4, 4.6, 4.6, 19.4)

        // 11. 精密几何项目工作区文件夹（闭合态）
        case .workspaceFolder:
            let p = CGMutablePath()
            p.move(to: CGPoint(x: 3.2, y: 7.4))
            p.addArc(tangent1End: CGPoint(x: 3.2, y: 4.8), tangent2End: CGPoint(x: 5.8, y: 4.8), radius: 2.4)
            p.addLine(to: CGPoint(x: 9.2, y: 4.8))
            p.addLine(to: CGPoint(x: 11.4, y: 7.2))
            p.addLine(to: CGPoint(x: 18.4, y: 7.2))
            p.addArc(tangent1End: CGPoint(x: 20.8, y: 7.2), tangent2End: CGPoint(x: 20.8, y: 9.8), radius: 2.4)
            p.addLine(to: CGPoint(x: 20.8, y: 16.8))
            p.addArc(tangent1End: CGPoint(x: 20.8, y: 19.2), tangent2End: CGPoint(x: 18.4, y: 19.2), radius: 2.4)
            p.addLine(to: CGPoint(x: 5.6, y: 19.2))
            p.addArc(tangent1End: CGPoint(x: 3.2, y: 19.2), tangent2End: CGPoint(x: 3.2, y: 16.8), radius: 2.4)
            p.closeSubpath()
            if filled {
                cg.addPath(p)
                cg.fillPath()
            } else {
                cg.addPath(p)
                cg.strokePath()
                strokeLine(7.0, 13.6, 12.8, 13.6)
            }

        // 12. 精密几何项目工作区文件夹（展开态：前盖微斜打开）
        case .workspaceFolderOpen:
            let back = CGMutablePath()
            back.move(to: CGPoint(x: 3.2, y: 17.2))
            back.addLine(to: CGPoint(x: 3.2, y: 7.0))
            back.addArc(tangent1End: CGPoint(x: 3.2, y: 4.8), tangent2End: CGPoint(x: 5.4, y: 4.8), radius: 2.2)
            back.addLine(to: CGPoint(x: 9.0, y: 4.8))
            back.addLine(to: CGPoint(x: 11.0, y: 7.0))
            back.addLine(to: CGPoint(x: 17.6, y: 7.0))
            back.addArc(tangent1End: CGPoint(x: 19.6, y: 7.0), tangent2End: CGPoint(x: 19.6, y: 9.0), radius: 2.0)
            back.addLine(to: CGPoint(x: 19.6, y: 10.6))
            cg.addPath(back)
            cg.strokePath()

            let front = CGMutablePath()
            front.move(to: CGPoint(x: 5.0, y: 19.0))
            front.addLine(to: CGPoint(x: 18.2, y: 19.0))
            front.addArc(tangent1End: CGPoint(x: 19.8, y: 19.0), tangent2End: CGPoint(x: 20.3, y: 17.4), radius: 1.6)
            front.addLine(to: CGPoint(x: 21.4, y: 12.6))
            front.addArc(tangent1End: CGPoint(x: 21.8, y: 10.8), tangent2End: CGPoint(x: 20.0, y: 10.8), radius: 1.6)
            front.addLine(to: CGPoint(x: 6.4, y: 10.8))
            front.addArc(tangent1End: CGPoint(x: 4.8, y: 10.8), tangent2End: CGPoint(x: 4.3, y: 12.4), radius: 1.6)
            front.addLine(to: CGPoint(x: 3.2, y: 17.4))
            front.addArc(tangent1End: CGPoint(x: 2.9, y: 19.0), tangent2End: CGPoint(x: 5.0, y: 19.0), radius: 1.6)
            cg.addPath(front)
            cg.strokePath()

        // 13. 新建项目工作区（文件夹 + 右下微十字）
        case .newProject:
            let p = CGMutablePath()
            p.move(to: CGPoint(x: 12.6, y: 18.8))
            p.addLine(to: CGPoint(x: 5.4, y: 18.8))
            p.addArc(tangent1End: CGPoint(x: 3.2, y: 18.8), tangent2End: CGPoint(x: 3.2, y: 16.6), radius: 2.2)
            p.addLine(to: CGPoint(x: 3.2, y: 7.2))
            p.addArc(tangent1End: CGPoint(x: 3.2, y: 5.0), tangent2End: CGPoint(x: 5.4, y: 5.0), radius: 2.2)
            p.addLine(to: CGPoint(x: 9.0, y: 5.0))
            p.addLine(to: CGPoint(x: 11.2, y: 7.4))
            p.addLine(to: CGPoint(x: 18.4, y: 7.4))
            p.addArc(tangent1End: CGPoint(x: 20.6, y: 7.4), tangent2End: CGPoint(x: 20.6, y: 9.6), radius: 2.2)
            p.addLine(to: CGPoint(x: 20.6, y: 12.0))
            cg.addPath(p)
            cg.strokePath()

            strokeLine(17.4, 14.2, 17.4, 20.0)
            strokeLine(14.5, 17.1, 20.3, 17.1)

        // 14. Antigravity 全局工作区：极简双轨道引力星环
        case .globalOrbit:
            strokeCircle(cx: 12.0, cy: 12.0, r: 7.6)
            cg.saveGState()
            cg.translateBy(x: 12.0, y: 12.0)
            cg.rotate(by: -CGFloat.pi / 6.0)
            cg.addEllipse(in: CGRect(x: -9.2, y: -3.2, width: 18.4, height: 6.4))
            cg.strokePath()
            cg.restoreGState()
            fillCircle(cx: 12.0, cy: 12.0, r: 1.55)

        // 15. 精密 Git 分支
        case .gitBranch:
            strokeCircle(cx: 7.2, cy: 6.0, r: 2.2)
            strokeCircle(cx: 17.0, cy: 7.6, r: 2.2)
            strokeCircle(cx: 7.2, cy: 18.2, r: 2.2)
            strokeLine(7.2, 8.2, 7.2, 16.0)
            let curve = CGMutablePath()
            curve.move(to: CGPoint(x: 17.0, y: 9.8))
            curve.addCurve(
                to: CGPoint(x: 7.2, y: 14.6),
                control1: CGPoint(x: 17.0, y: 14.0),
                control2: CGPoint(x: 11.5, y: 13.0)
            )
            cg.addPath(curve)
            cg.strokePath()

        // 16. 桌面主机终端（窄边屏幕 + 内嵌微命令符 + 纤细底座）
        case .hostTerminal:
            strokeRoundedRect(CGRect(x: 3.0, y: 4.2, width: 18.0, height: 12.4), radius: 2.6)
            strokeLine(7.4, 20.0, 16.6, 20.0)
            strokeLine(12.0, 16.6, 12.0, 19.8)
            // 屏幕内微提示符 >_
            let prompt = CGMutablePath()
            prompt.move(to: CGPoint(x: 7.4, y: 8.6))
            prompt.addLine(to: CGPoint(x: 9.6, y: 10.4))
            prompt.addLine(to: CGPoint(x: 7.4, y: 12.2))
            cg.addPath(prompt)
            cg.strokePath()
            strokeLine(11.6, 12.2, 14.8, 12.2)

        // 17. 代码文件浏览
        case .codeFiles:
            let page = CGMutablePath()
            page.move(to: CGPoint(x: 6.2, y: 3.4))
            page.addLine(to: CGPoint(x: 14.2, y: 3.4))
            page.addLine(to: CGPoint(x: 18.6, y: 7.8))
            page.addLine(to: CGPoint(x: 18.6, y: 18.6))
            page.addArc(tangent1End: CGPoint(x: 18.6, y: 20.6), tangent2End: CGPoint(x: 16.6, y: 20.6), radius: 2.0)
            page.addLine(to: CGPoint(x: 6.8, y: 20.6))
            page.addArc(tangent1End: CGPoint(x: 4.8, y: 20.6), tangent2End: CGPoint(x: 4.8, y: 18.6), radius: 2.0)
            page.addLine(to: CGPoint(x: 4.8, y: 5.4))
            page.addArc(tangent1End: CGPoint(x: 4.8, y: 3.4), tangent2End: CGPoint(x: 6.8, y: 3.4), radius: 2.0)
            cg.addPath(page)
            cg.strokePath()
            strokeLine(14.0, 3.6, 14.0, 8.0)
            strokeLine(14.0, 8.0, 18.4, 8.0)
            // 极简 < > 代码微标
            let chevL = CGMutablePath()
            chevL.move(to: CGPoint(x: 10.0, y: 12.2))
            chevL.addLine(to: CGPoint(x: 8.0, y: 14.2))
            chevL.addLine(to: CGPoint(x: 10.0, y: 16.2))
            cg.addPath(chevL)
            cg.strokePath()
            let chevR = CGMutablePath()
            chevR.move(to: CGPoint(x: 13.6, y: 12.2))
            chevR.addLine(to: CGPoint(x: 15.6, y: 14.2))
            chevR.addLine(to: CGPoint(x: 13.6, y: 16.2))
            cg.addPath(chevR)
            cg.strokePath()

        // 18. 代码变更 Diff 审查
        case .diffReview:
            strokeRoundedRect(CGRect(x: 3.2, y: 4.0, width: 17.6, height: 16.0), radius: 2.8)
            strokeLine(12.0, 4.2, 12.0, 19.8)
            strokeLine(5.8, 12.0, 9.4, 12.0)
            strokeLine(14.6, 12.0, 18.2, 12.0)
            strokeLine(16.4, 10.2, 16.4, 13.8)

        // 19. 终端命令提示符 >_
        case .terminalCommand:
            let p = CGMutablePath()
            p.move(to: CGPoint(x: 4.6, y: 7.4))
            p.addLine(to: CGPoint(x: 9.8, y: 12.0))
            p.addLine(to: CGPoint(x: 4.6, y: 16.6))
            cg.addPath(p)
            cg.strokePath()
            strokeLine(11.8, 16.6, 19.4, 16.6)

        // 20. 执行计划清单
        case .planChecklist:
            let check = CGMutablePath()
            check.move(to: CGPoint(x: 3.8, y: 7.4))
            check.addLine(to: CGPoint(x: 5.8, y: 9.4))
            check.addLine(to: CGPoint(x: 9.0, y: 5.6))
            cg.addPath(check)
            cg.strokePath()
            strokeLine(11.6, 7.6, 20.0, 7.6)

            strokeCircle(cx: 6.2, cy: 13.2, r: 1.55)
            strokeLine(11.6, 13.2, 20.0, 13.2)

            strokeCircle(cx: 6.2, cy: 18.4, r: 1.55)
            strokeLine(11.6, 18.4, 17.4, 18.4)

        // 21. 精密几何权限护盾
        case .shieldApproval:
            let s = CGMutablePath()
            s.move(to: CGPoint(x: 12.0, y: 3.0))
            s.addLine(to: CGPoint(x: 19.6, y: 6.0))
            s.addLine(to: CGPoint(x: 19.6, y: 12.2))
            s.addCurve(
                to: CGPoint(x: 12.0, y: 20.8),
                control1: CGPoint(x: 19.6, y: 16.6),
                control2: CGPoint(x: 16.0, y: 19.3)
            )
            s.addCurve(
                to: CGPoint(x: 4.4, y: 12.2),
                control1: CGPoint(x: 8.0, y: 19.3),
                control2: CGPoint(x: 4.4, y: 16.6)
            )
            s.addLine(to: CGPoint(x: 4.4, y: 6.0))
            s.closeSubpath()
            cg.addPath(s)
            cg.strokePath()

            let diamond = CGMutablePath()
            diamond.move(to: CGPoint(x: 12.0, y: 8.6))
            diamond.addLine(to: CGPoint(x: 14.6, y: 11.4))
            diamond.addLine(to: CGPoint(x: 12.0, y: 14.2))
            diamond.addLine(to: CGPoint(x: 9.4, y: 11.4))
            diamond.closeSubpath()
            cg.addPath(diamond)
            cg.fillPath()

        // 22. Google / Antigravity 锐利四芒菱星（思考与轨迹）
        case .sparkleTrace:
            let star = CGMutablePath()
            star.move(to: CGPoint(x: 12.0, y: 3.2))
            star.addQuadCurve(to: CGPoint(x: 20.8, y: 12.0), control: CGPoint(x: 12.8, y: 11.2))
            star.addQuadCurve(to: CGPoint(x: 12.0, y: 20.8), control: CGPoint(x: 12.8, y: 12.8))
            star.addQuadCurve(to: CGPoint(x: 3.2, y: 12.0), control: CGPoint(x: 11.2, y: 12.8))
            star.addQuadCurve(to: CGPoint(x: 12.0, y: 3.2), control: CGPoint(x: 11.2, y: 11.2))
            star.closeSubpath()
            cg.addPath(star)
            if filled {
                cg.fillPath()
            } else {
                cg.strokePath()
            }

        // 23. 精密上下文遥测仪表
        case .contextGauge:
            let arc = CGMutablePath()
            arc.addArc(center: CGPoint(x: 12, y: 12.8), radius: 7.4, startAngle: CGFloat.pi * 0.78, endAngle: CGFloat.pi * 2.22, clockwise: false)
            cg.addPath(arc)
            cg.strokePath()
            strokeLine(12.0, 12.8, 16.0, 8.8)
            fillCircle(cx: 12.0, cy: 12.8, r: 1.55)

        // 24. 发送上箭头
        case .sendArrow:
            strokeLine(12.0, 19.6, 12.0, 4.8)
            let head = CGMutablePath()
            head.move(to: CGPoint(x: 6.0, y: 10.6))
            head.addLine(to: CGPoint(x: 12.0, y: 4.4))
            head.addLine(to: CGPoint(x: 18.0, y: 10.6))
            cg.addPath(head)
            cg.strokePath()

        // 25. 停止圆角方块
        case .stopSquare:
            fillRoundedRect(CGRect(x: 6.0, y: 6.0, width: 12.0, height: 12.0), radius: 2.6)

        // 26. 快捷指令 /
        case .slashCommand:
            strokeLine(16.0, 3.8, 8.0, 20.2)

        // 27. Apple Watch 协同（精简几何表体 + 无线信号弧）
        case .watchSync:
            strokeRoundedRect(CGRect(x: 7.4, y: 6.4, width: 9.2, height: 11.2), radius: 2.6)
            strokeLine(9.6, 6.2, 10.1, 3.4)
            strokeLine(14.4, 6.2, 13.9, 3.4)
            strokeLine(9.6, 17.8, 10.1, 20.6)
            strokeLine(14.4, 17.8, 13.9, 20.6)
            // 右侧微信号弧
            let w1 = CGMutablePath()
            w1.addArc(center: CGPoint(x: 17.2, y: 12.0), radius: 3.4, startAngle: -CGFloat.pi * 0.34, endAngle: CGFloat.pi * 0.34, clockwise: false)
            cg.addPath(w1)
            cg.strokePath()

        // 28. 几何图钉
        case .pin:
            let p = CGMutablePath()
            p.move(to: CGPoint(x: 9.2, y: 4.4))
            p.addLine(to: CGPoint(x: 14.8, y: 4.4))
            p.addLine(to: CGPoint(x: 14.0, y: 10.2))
            p.addLine(to: CGPoint(x: 17.0, y: 13.4))
            p.addLine(to: CGPoint(x: 7.0, y: 13.4))
            p.addLine(to: CGPoint(x: 10.0, y: 10.2))
            p.closeSubpath()
            cg.addPath(p)
            if filled { cg.fillPath() } else { cg.strokePath() }
            strokeLine(12.0, 13.4, 12.0, 20.2)

        // 29. 几何星标
        case .star:
            let p = CGMutablePath()
            let cx: CGFloat = 12, cy: CGFloat = 12
            let outer: CGFloat = 8.2, inner: CGFloat = 3.7
            for i in 0..<10 {
                let angle = -CGFloat.pi / 2 + CGFloat(i) * CGFloat.pi / 5
                let r = i % 2 == 0 ? outer : inner
                let pt = CGPoint(x: cx + cos(angle) * r, y: cy + sin(angle) * r)
                if i == 0 { p.move(to: pt) } else { p.addLine(to: pt) }
            }
            p.closeSubpath()
            cg.addPath(p)
            if filled { cg.fillPath() } else { cg.strokePath() }

        // 30. 精密复制
        case .copy:
            strokeRoundedRect(CGRect(x: 8.6, y: 8.4, width: 11.2, height: 12.0), radius: 2.2)
            let back = CGMutablePath()
            back.move(to: CGPoint(x: 6.6, y: 15.6))
            back.addLine(to: CGPoint(x: 5.8, y: 15.6))
            back.addArc(tangent1End: CGPoint(x: 4.2, y: 15.6), tangent2End: CGPoint(x: 4.2, y: 14.0), radius: 1.6)
            back.addLine(to: CGPoint(x: 4.2, y: 5.4))
            back.addArc(tangent1End: CGPoint(x: 4.2, y: 3.8), tangent2End: CGPoint(x: 5.8, y: 3.8), radius: 1.6)
            back.addLine(to: CGPoint(x: 13.8, y: 3.8))
            back.addArc(tangent1End: CGPoint(x: 15.4, y: 3.8), tangent2End: CGPoint(x: 15.4, y: 5.4), radius: 1.6)
            back.addLine(to: CGPoint(x: 15.4, y: 6.2))
            cg.addPath(back)
            cg.strokePath()

        // 31. 精密分享
        case .share:
            strokeLine(12.0, 14.4, 12.0, 4.6)
            let arrow = CGMutablePath()
            arrow.move(to: CGPoint(x: 8.2, y: 8.2))
            arrow.addLine(to: CGPoint(x: 12.0, y: 4.4))
            arrow.addLine(to: CGPoint(x: 15.8, y: 8.2))
            cg.addPath(arrow)
            cg.strokePath()

            let tray = CGMutablePath()
            tray.move(to: CGPoint(x: 5.2, y: 13.0))
            tray.addLine(to: CGPoint(x: 5.2, y: 17.8))
            tray.addArc(tangent1End: CGPoint(x: 5.2, y: 19.8), tangent2End: CGPoint(x: 7.2, y: 19.8), radius: 2.0)
            tray.addLine(to: CGPoint(x: 16.8, y: 19.8))
            tray.addArc(tangent1End: CGPoint(x: 18.8, y: 19.8), tangent2End: CGPoint(x: 18.8, y: 17.8), radius: 2.0)
            tray.addLine(to: CGPoint(x: 18.8, y: 13.0))
            cg.addPath(tray)
            cg.strokePath()

        // 32. 精密加号
        case .plus:
            strokeLine(12.0, 4.0, 12.0, 20.0)
            strokeLine(4.0, 12.0, 20.0, 12.0)

        // 33. 律动脉冲波形
        case .activityPulse:
            strokeLine(4.6, 10.0, 4.6, 14.0)
            strokeLine(9.5, 6.4, 9.5, 17.6)
            strokeLine(14.5, 8.6, 14.5, 15.4)
            strokeLine(19.4, 10.4, 19.4, 13.6)
        }
    }
}

/// 便捷渲染模板图标：自动响应 SwiftUI 的 .foregroundStyle / .tint / Button 高亮态
struct AgyGlyph: View {
    let kind: AgyIconKind
    var size: CGFloat = 18
    var weight: CGFloat = 1.65
    var filled: Bool = false

    var body: some View {
        Image(uiImage: AgyIcon.templateImage(kind, size: size, weight: weight, filled: filled))
            .renderingMode(.template)
            .interpolation(.high)
            .frame(width: size, height: size)
    }
}
