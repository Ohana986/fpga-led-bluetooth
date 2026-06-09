// ============================================================
// rgb_bluetooth_top.v  —— 系统总顶层
// 手机APP → CH9143(BLE/UART) → bt_cmd_layer → rgb_ctrl_top → WS2812
// 上电自复位（POR），不需要外部 rst_n 引脚
// ============================================================
module rgb_bluetooth_top #(
    parameter LED_NUM      = 8,
    parameter CLKS_PER_BIT = 434      // 50MHz / 115200
)(
    input  wire       clk_50m,
    input  wire       bt_rx,          // 接 CH9143 TXD
    output wire       ws2812_dout,    // 接 WS2812 DIN
    output wire [3:0] led_dbg
);

    // ---------------- 上电复位 ----------------
    reg [15:0] por_cnt = 16'd0;
    reg        rst_n   = 1'b0;
    always @(posedge clk_50m) begin
        if (por_cnt != 16'hFFFF) begin
            por_cnt <= por_cnt + 1'b1;
            rst_n   <= 1'b0;
        end else begin
            rst_n   <= 1'b1;
        end
    end

    // ---------------- 参数总线 ----------------
    wire [4:0] mode, color_sel;
    wire [7:0] custom_r, custom_g, custom_b;
    wire [7:0] brightness, speed;
    wire       direction, play_en, clear_en, auto_en;
    wire [7:0] music_level;
    wire       cmd_valid;
    wire       frame_done, busy;
    wire [191:0] ext_rgb;

    // ---------------- 蓝牙命令中间层 ----------------
    bt_cmd_layer #(.CLKS_PER_BIT(CLKS_PER_BIT)) u_bt_cmd_layer (
        .clk(clk_50m), .rst_n(rst_n), .bt_rx(bt_rx),
        .mode(mode), .color_sel(color_sel),
        .custom_r(custom_r), .custom_g(custom_g), .custom_b(custom_b),
        .brightness(brightness), .speed(speed),
        .direction(direction), .play_en(play_en),
        .clear_en(clear_en),
        .music_level(music_level),
        .auto_en(auto_en), .cmd_valid(cmd_valid), .ext_rgb(ext_rgb),
        .dbg_rx_data(), .dbg_rx_ready(), .dbg_cmd(), .dbg_frame_valid()
    );

    // ---------------- RGB 控制顶层 ----------------
    rgb_ctrl_top #(.LED_NUM(LED_NUM)) u_rgb_ctrl_top (
        .clk(clk_50m), .rst_n(rst_n),
        .mode(mode), .color_sel(color_sel),
        .custom_r(custom_r), .custom_g(custom_g), .custom_b(custom_b),
        .brightness(brightness), .speed(speed),
        .direction(direction), .play_en(play_en),
        .music_level(music_level),
        .auto_en(auto_en), .ext_rgb(ext_rgb),
        .ws2812_dout(ws2812_dout), .frame_done(frame_done), .busy(busy)
    );

    // ---------------- 调试 LED ----------------
    debug_status u_debug_status (
        .clk(clk_50m), .rst_n(rst_n),
        .cmd_valid(cmd_valid), .play_en(play_en),
        .busy(busy), .clear_en(clear_en),
        .led_dbg(led_dbg)
    );

endmodule
