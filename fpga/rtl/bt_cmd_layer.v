// ============================================================
// bt_cmd_layer.v
// UART RX -> command parser -> parameter registers.
// This layer stores parameters only; LED effects are generated elsewhere.
// ============================================================
module bt_cmd_layer #(
    parameter integer CLKS_PER_BIT = 434
)(
    input  wire         clk,
    input  wire         rst_n,
    input  wire         bt_rx,

    output wire [4:0]   mode,
    output wire [4:0]   color_sel,
    output wire [7:0]   custom_r,
    output wire [7:0]   custom_g,
    output wire [7:0]   custom_b,
    output wire [7:0]   brightness,
    output wire [7:0]   speed,
    output wire         direction,
    output wire         play_en,
    output wire         clear_en,
    output wire [7:0]   music_level,
    output wire         auto_en,
    output wire         cmd_valid,
    output wire [191:0] ext_rgb,

    output wire [7:0]   dbg_rx_data,
    output wire         dbg_rx_ready,
    output wire [7:0]   dbg_cmd,
    output wire         dbg_frame_valid
);

    wire [7:0]   rx_data;
    wire         rx_ready;
    wire [7:0]   cmd;
    wire [7:0]   d1;
    wire [7:0]   d2;
    wire [7:0]   d3;
    wire         frame_valid;
    wire         frame_error;
    wire [191:0] rgb_data;
    wire         rgb_valid;
    wire [7:0]   sensor_x_unused;
    wire [7:0]   sensor_y_unused;

    uart_rx #(.CLKS_PER_BIT(CLKS_PER_BIT)) u_uart_rx (
        .clk(clk),
        .rst_n(rst_n),
        .rx(bt_rx),
        .rx_data(rx_data),
        .rx_ready(rx_ready)
    );

    cmd_parser u_cmd_parser (
        .clk(clk),
        .rst_n(rst_n),
        .rx_data(rx_data),
        .rx_ready(rx_ready),
        .cmd(cmd),
        .d1(d1),
        .d2(d2),
        .d3(d3),
        .frame_valid(frame_valid),
        .frame_error(frame_error),
        .rgb_data(rgb_data),
        .rgb_valid(rgb_valid)
    );

    param_regs u_param_regs (
        .clk(clk),
        .rst_n(rst_n),
        .cmd(cmd),
        .d1(d1),
        .d2(d2),
        .d3(d3),
        .frame_valid(frame_valid),
        .rgb_data(rgb_data),
        .rgb_valid(rgb_valid),
        .ext_rgb(ext_rgb),
        .mode(mode),
        .color_sel(color_sel),
        .custom_r(custom_r),
        .custom_g(custom_g),
        .custom_b(custom_b),
        .brightness(brightness),
        .speed(speed),
        .direction(direction),
        .play_en(play_en),
        .clear_en(clear_en),
        .music_level(music_level),
        .sensor_x(sensor_x_unused),
        .sensor_y(sensor_y_unused),
        .auto_en(auto_en),
        .cmd_valid(cmd_valid)
    );

    assign dbg_rx_data     = rx_data;
    assign dbg_rx_ready    = rx_ready;
    assign dbg_cmd         = cmd;
    assign dbg_frame_valid = frame_valid;

endmodule
