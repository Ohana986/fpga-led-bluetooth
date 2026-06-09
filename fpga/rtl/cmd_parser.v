// ============================================================
// cmd_parser.v
// Parse two frame types from the BLE UART byte stream:
//   1) AA CMD D1 D2 D3 55
//   2) AA 12 R0 G0 B0 ... R7 G7 B7 55
//
// Pixel frames only produce data-valid pulses. They never change mode here.
// ============================================================
module cmd_parser (
    input  wire        clk,
    input  wire        rst_n,
    input  wire [7:0]  rx_data,
    input  wire        rx_ready,

    output reg  [7:0]  cmd,
    output reg  [7:0]  d1,
    output reg  [7:0]  d2,
    output reg  [7:0]  d3,
    output reg         frame_valid,
    output reg         frame_error,

    output reg  [191:0] rgb_data,
    output reg         rgb_valid
);

    localparam [7:0] HEAD    = 8'hAA;
    localparam [7:0] TAIL    = 8'h55;
    localparam [7:0] RGBCMD  = 8'h12;

    localparam [3:0] S_HEAD  = 4'd0;
    localparam [3:0] S_CMD   = 4'd1;
    localparam [3:0] S_D1    = 4'd2;
    localparam [3:0] S_D2    = 4'd3;
    localparam [3:0] S_D3    = 4'd4;
    localparam [3:0] S_TAIL  = 4'd5;
    localparam [3:0] S_RGB   = 4'd8;
    localparam [3:0] S_RTAIL = 4'd9;
    localparam [31:0] FRAME_TIMEOUT_CLKS = 32'd5_000_000; // 100 ms @ 50 MHz

    reg [3:0]   state;
    reg [4:0]   rgb_cnt;
    reg [31:0]  timeout_cnt;
    reg [191:0] rgb_buf;

    always @(posedge clk or negedge rst_n) begin
        if (!rst_n) begin
            state       <= S_HEAD;
            cmd         <= 8'd0;
            d1          <= 8'd0;
            d2          <= 8'd0;
            d3          <= 8'd0;
            frame_valid <= 1'b0;
            frame_error <= 1'b0;
            rgb_data    <= 192'd0;
            rgb_valid   <= 1'b0;
            rgb_cnt     <= 5'd0;
            timeout_cnt <= 32'd0;
            rgb_buf     <= 192'd0;
        end else begin
            frame_valid <= 1'b0;
            frame_error <= 1'b0;
            rgb_valid   <= 1'b0;

            if (rx_ready) begin
                timeout_cnt <= 32'd0;
                case (state)
                    S_HEAD: begin
                        if (rx_data == HEAD) state <= S_CMD;
                    end

                    S_CMD: begin
                        cmd <= rx_data;
                        if (rx_data == RGBCMD) begin
                            rgb_cnt <= 5'd0;
                            state   <= S_RGB;
                        end else begin
                            state   <= S_D1;
                        end
                    end

                    S_D1: begin
                        d1    <= rx_data;
                        state <= S_D2;
                    end

                    S_D2: begin
                        d2    <= rx_data;
                        state <= S_D3;
                    end

                    S_D3: begin
                        d3    <= rx_data;
                        state <= S_TAIL;
                    end

                    S_TAIL: begin
                        if (rx_data == TAIL) begin
                            frame_valid <= 1'b1;
                            state       <= S_HEAD;
                        end else begin
                            frame_error <= 1'b1;
                            state       <= (rx_data == HEAD) ? S_CMD : S_HEAD;
                        end
                    end

                    S_RGB: begin
                        rgb_buf[rgb_cnt*8 +: 8] <= rx_data;
                        if (rgb_cnt == 5'd23) begin
                            rgb_data <= {rx_data, rgb_buf[183:0]};
                            state    <= S_RTAIL;
                        end else begin
                            rgb_cnt <= rgb_cnt + 1'b1;
                        end
                    end

                    S_RTAIL: begin
                        if (rx_data == TAIL) begin
                            rgb_valid <= 1'b1;
                            state     <= S_HEAD;
                        end else begin
                            frame_error <= 1'b1;
                            state       <= (rx_data == HEAD) ? S_CMD : S_HEAD;
                        end
                    end

                    default: state <= S_HEAD;
                endcase
            end else if (state != S_HEAD) begin
                if (timeout_cnt >= FRAME_TIMEOUT_CLKS - 32'd1) begin
                    state       <= S_HEAD;
                    rgb_cnt     <= 5'd0;
                    timeout_cnt <= 32'd0;
                    frame_error <= 1'b1;
                end else begin
                    timeout_cnt <= timeout_cnt + 1'b1;
                end
            end else begin
                timeout_cnt <= 32'd0;
            end
        end
    end

endmodule
