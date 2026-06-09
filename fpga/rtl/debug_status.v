// ============================================================
// debug_status.v
// 板载 LED 状态指示，方便验收/调试
//   led_dbg[0] 收到蓝牙命令闪一下（cmd_valid 拉长可见）
//   led_dbg[1] 播放状态 play_en
//   led_dbg[2] WS2812 正在刷新 busy
//   led_dbg[3] 当前是否清屏/关灯
// 注：板载 LED 若为低有效，在顶层取反即可
// ============================================================
module debug_status (
    input  wire       clk,
    input  wire       rst_n,
    input  wire       cmd_valid,
    input  wire       play_en,
    input  wire       busy,
    input  wire       clear_en,
    output wire [3:0] led_dbg
);

    // 把 cmd_valid 单拍脉冲拉长成约 50ms 可见闪烁
    reg [21:0] blink_cnt;
    reg        cmd_led;
    always @(posedge clk or negedge rst_n) begin
        if (!rst_n) begin
            blink_cnt <= 22'd0;
            cmd_led   <= 1'b0;
        end else begin
            if (cmd_valid) begin
                cmd_led   <= 1'b1;
                blink_cnt <= 22'd2_500_000;   // 50ms @50MHz
            end else if (blink_cnt != 0) begin
                blink_cnt <= blink_cnt - 1'b1;
            end else begin
                cmd_led <= 1'b0;
            end
        end
    end

    assign led_dbg[0] = cmd_led;
    assign led_dbg[1] = play_en;
    assign led_dbg[2] = busy;
    assign led_dbg[3] = clear_en;

endmodule
